# AutoLedger 项目上下文（开发交接文件）

> **维护规则：每完成一个重要开发阶段，必须主动更新本文件，使其始终反映项目最新状态。**
> 更新范围包括：已完成功能、验证结果、APK 路径与哈希、未验证项清单、下一步计划、新踩的坑与新架构决策。
> 本文件是跨会话交接的唯一权威来源，不要让它过期。

最后更新：2026-10-07（完成 GitHub 公开发布准备：密钥与隐私审计、独立公开仓库、首页 README 和 v0.6.5 Release 说明；App 与交付包仍为 **0.6.5 / versionCode 12**；见文末第 40～41 节）

---

## 1. 项目目标与核心功能

AutoLedger 是一个 Android 自动记账 App。

用户在微信支付产生扣款后，App 在**用户主动授予 Android「通知使用权」**的前提下，自动读取微信产生的支付相关通知，从通知中提取交易金额与交易时间，自动生成账单。

**关于自动归类（2026-09-22 重写）**：本节原先写的是「从通知中提取金额、**商户名称**，并根据商户名称自动归类」。真机样本证明**通知里没有商户名**（见第 4 节），那个前提不成立。

现在的做法是：用**金额 + 时段 + 重复模式**推断分类，结果标记为「**推测**」，由用户一键确认或改；用户明确勾选学习后才记住模式，下次命中仍标为规则推测。这是推断不是事实，所以推测态必须在界面上和已确认分得开——错的分类若被当成事实，会连带污染统计，而用户不会知道哪几笔是猜的。

推导规则表的设计沿用原阶段四（用户自定义 > 历史规则 > 内置启发式），只是规则的键从「商户关键词」换成了「金额 + 时段」。

核心约束（不可违反）：

- **不使用**任何破解微信、Hook 微信、读取微信私有数据库、逆向微信、无障碍**模拟点击**等方式。
- 只通过 Android 官方 `NotificationListenerService` 获取用户已授权访问的通知。
- **所有交易数据仅保存在本机**，不上传通知内容到任何服务器。
- 不请求与核心功能无关的权限。
- 正式模式只处理**允许列表**内的支付来源。

**2026-10-03 补记（原文与后几轮的实现曾经互相矛盾，这里说清）**：上面第一条禁止的是
无障碍**模拟点击**，「另找数据源」那一段也排除过「无障碍读屏」。但自第 27 节（2026-09-24）
起，用户**明确授权**了另一件事并且它已成为正式功能：`EnhancedCaptureService` 是一个
**只读**的 `AccessibilityService`，只声明 `canRetrieveWindowContent`，只读文本与
`contentDescription`，**不点击、不模拟手势、不读输入框、不截屏、不 Hook、不读任何应用的私有数据库**，
且 `android:packageNames` 只限微信与支付宝。这是「读屏」，不是「点屏」。
第 4 节那段「除非用户主动放开这条约束」描述的正是这次放开；`docs/research/` 的
【C】级清单针对的是**第三方那套做法**（点击、自更新、时间窗去重），**依然不得采用**。

这是第一版 MVP：优先保证核心链路真实可运行，不为界面美观增加不必要的复杂度。

### 开源复用政策（2026-09-28 起，取代旧「默认独立实现」原则）

**最高工程目标：优先实现功能，并保证功能正确、稳定、安全、可维护。** 评价一个实现方案看：功能是否真正可用、是否覆盖真实场景、是否稳定、是否避免漏记/错记/重复记账、是否保护现有用户数据、是否易测试维护、是否与现有架构兼容、是否符合第三方许可证。**不再把「是否完全独立原创实现」作为选型标准**——成熟开源项目已经解决的问题，不为形式上的原创重新造一套更差、更不稳定的轮子。

**允许范围**：对确认采用 MIT 等宽松许可证的项目（SmartLedger、Seamless 均已核实为 MIT，见 `docs/research/SmartLedger与Seamless参考研究.md` 第 2 节；两项目源码本地副本在 `docs/reference-source/`，未入库，各自 LICENSE 原样保留），允许阅读源码、分析、参考架构/算法/正则/状态机/边界条件处理/测试样例，以及局部复制、移植、修改、改写、重构、按误解记账架构重新适配后整合。SmartLedger / Seamless 的新定位：**功能实现参考项目 + 开源实现候选来源**，允许组合多家之长，不要求整体模仿。前提：动手前**必须核实实际使用代码对应版本/文件的许可证**，不凭项目名称或过去印象假设。

**许可证合规是硬性要求**（实际复制/修改/移植第三方代码时必须履行并记录）：

- 记录来源项目与仓库、对应许可证、原版权声明、所移植模块、是否修改、attribution 位置，统一放入 `THIRD_PARTY_NOTICES.md`（首次实际复用时建立）。
- 必须保留原 LICENSE / copyright notice；不得删除原作者版权信息后冒充完全原创。
- MIT/BSD/Apache：先确认具体许可证要求，再在允许范围内复用。GPL/AGPL/LGPL：引入前必须先评估许可证影响并报告。许可证不明：只研究思想，不直接复制代码。无许可证：默认没有复制与再分发权。无法确定时先报告许可证风险，不擅自引入。
- **禁止通过改变量名/改结构/AI 重写规避许可证**——既不道德，也不改变衍生作品性质。

**移植纪律**（取成熟部分，不做整体换血）：

- 移植前必须先与误解记账现有实现对比：哪部分值得保留、哪部分值得移植、哪部分现有实现更好、数据模型是否兼容、是否破坏现有功能与测试、是否引入新权限、是否影响隐私与 Room 数据。
- 优先把第三方实现**适配进误解记账现有架构**（Capture → Parse → Enrich → Correlate → Dedup → Classify → Persist），而不是让误解记账迁就外部架构。已有能力（BigDecimal 金额、分类五态与显式学习、fingerprint 去重、Room 迁移链、备份/导入导出、预算统计）不为模仿而推倒重来。
- 不为移植自动引入整个依赖树；优先复用现有依赖，确需新增必须说明用途、许可证、APK 体积影响与维护风险。
- 第三方代码不是天然正确：移植必须经代码审计、适配、测试与真实样本验证；金额解析、商户解析、支付完成状态、退款、转账、红包、免密/自动扣款、聚合/重复通知、Dedup 等自动记账核心路径重点检查。
- **真实样本优先级最高**：支付识别以 `samples/` 真实通知样本为准（如支付宝免密扣款真实通知），与第三方项目规则冲突时优先保证真实样本正确。
- 数据安全红线不因复用放松：不做 destructive migration、不丢真实账单、不破坏 backup/import-export 兼容、不降低 dedup 与分类准确率、不删现有 regression tests、不偷偷增加敏感权限、不引入不必要的网络依赖。

**研究第三方项目的标准流程**：确认许可证 → 定位目标功能相关代码 → 与现有实现 diff/架构对比 → 决定（保留现有 / 参考思路 / 局部移植 / 改写移植 / 组合实现）→ 适配现有架构 → 补 regression tests → 真实样本验证 → attribution → 完整回归 → 单独 commit。

旧原则下完成的研究结论仍然有效：`docs/research/` 的【C】级清单（无障碍采集、自更新链路、时间窗去重等）与本项目硬约束、数据安全直接冲突，**依然不得采用**；历史研究文档中「当时采用独立实现」的记录是历史事实，不再改写。

---

## 2. 技术栈与项目结构

### 技术栈

| 项目 | 版本 / 选择 |
|---|---|
| 语言 | Kotlin 2.0.21 |
| 构建 | Gradle 8.9（项目内 wrapper）+ AGP 8.7.3 |
| 注解处理 | KSP 2.0.21-1.0.28 |
| UI | Jetpack Compose（BOM 2024.10.01）+ Material 3 |
| 架构 | MVVM |
| 本地存储 | Room 2.6.1 + DataStore Preferences 1.1.7 |
| 导航 | Navigation Compose 2.8.9 |
| 最低版本 | minSdk 26 / targetSdk 34 / compileSdk 34 |
| JDK | 17（Temurin） |

未使用 Hilt：第一版只有两个 Repository，手动依赖容器足够，避免为 MVP 引入无用抽象。

### 项目结构

```
D:\autoledger\
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── local.properties              # sdk.dir=C:\Android\Sdk（不进版本库）
├── PROJECT_CONTEXT.md            # 本文档，跨会话交接的权威来源
├── AGENTS.md                     # 给 AI 编码工具的接手指南，只做导航，细节指向本文档
├── gradle/libs.versions.toml     # 版本目录，所有依赖版本集中在此
├── samples/                      # 真实通知样本原文，解析器测试用例的唯一来源
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── res/                  # values / values-night / mipmap-anydpi-v26 / drawable
        │   └── java/com/autoledger/
        │       ├── AutoLedgerApp.kt              # Application，手动依赖容器
        │       ├── MainActivity.kt
        │       ├── data/
        │       │   ├── model/NotificationData.kt          # 与 Android API 解耦的通知数据（含诊断字段）
        │       │   ├── model/NormalizedNotification.kt     # 归一化结果（含 [N条] 的 N）
        │       │   ├── model/TransactionCandidate.kt      # 解析出的候选交易
        │       │   ├── model/Category.kt                  # 内置分类枚举
        │       │   ├── model/TimeBucket.kt                # 时段（分类规则按它聚合）
        │       │   ├── local/AppDatabase.kt               # Room 数据库，当前 v11，MIGRATIONS 数组
        │       │   ├── local/DebugNotificationEntity.kt   # 调试日志表
        │       │   ├── local/DebugNotificationDao.kt
        │       │   ├── local/TransactionEntity.kt         # 交易表
        │       │   ├── local/TransactionDao.kt
        │       │   ├── local/CategoryRuleEntity.kt        # 用户教出的「金额+时段→分类」规则
        │       │   ├── local/CategoryRuleDao.kt
        │       │   ├── local/BigDecimalConverter.kt       # 金额以字符串落库，不经浮点
        │       │   ├── local/CategoryConverters.kt        # 分类与时段枚举的存取
        │       │   ├── repository/DebugLogRepository.kt
        │       │   └── repository/TransactionRepository.kt
        │       ├── classify/TransactionClassifier.kt      # 分类建议：规则优先，其次内置启发式
        │       ├── notification/
        │       │   ├── WeChatNotificationListenerService.kt  # 通知监听服务
        │       │   ├── NotificationExtractor.kt              # StatusBarNotification → NotificationData
        │       │   ├── PaymentNotificationParser.kt          # NotificationData → TransactionCandidate?
        │       │   └── PaymentHint.kt                        # 调试期"疑似支付"关键词（非解析器）
        │       ├── settings/AppSettingsRepository.kt         # DataStore 设置
        │       ├── util/
        │       │   ├── Fingerprint.kt                        # SHA-256 指纹，去重用
        │       │   ├── MoneyFormat.kt                        # 金额显示（只用于展示）
        │       │   ├── NotificationAccess.kt                 # 通知使用权检测/跳转
        │       │   └── TimeFormat.kt
        │       └── ui/
        │           ├── navigation/AutoLedgerNavHost.kt       # 底部导航 + 路由
        │           ├── home/          HomeScreen / HomeViewModel
        │           ├── bills/         BillsScreen / BillsViewModel / BillsSummary
        │           ├── stats/         StatsScreen / StatsViewModel / StatsSummary（月统计）
        │           ├── settings/      SettingsScreen / SettingsViewModel
        │           ├── debug/         DebugLogScreen / DebugLogViewModel / DebugLogExport
        │           ├── common/        Components / NotificationAccessUi
        │           └── theme/         Color / Theme / Type
        ├── test/java/com/autoledger/                        # 71 个 JVM 测试
        │   ├── notification/{PaymentNotificationParserTest, NotificationNormalizerTest,
        │   │                 NotificationProcessorTest}.kt
        │   ├── data/repository/TransactionRepositoryTest.kt
        │   ├── classify/TransactionClassifierTest.kt
        │   ├── ui/bills/BillsSummaryTest.kt
        │   ├── ui/stats/StatsSummaryTest.kt
        │   ├── ui/debug/DebugLogExportTest.kt
        │   └── util/MoneyFormatTest.kt
        └── androidTest/java/com/autoledger/                 # 6 个 instrumentation 测试
            ├── notification/NotificationPipelineTest.kt     # 提取→归一化→解析→真实 Room
            └── data/local/MigrationTest.kt                  # Room 迁移（v4→v5、v1→v5）
```

`app/schemas/com.autoledger.data.local.AppDatabase/` 存放导出的 schema JSON（`exportSchema = true`），
迁移测试靠它建出历史版本的数据库。

### 关键数据模型

`NotificationData`（与框架解耦，便于后续测试）：

```kotlin
data class NotificationData(
    val packageName: String,
    val notificationKey: String,
    val notificationId: Int,
    val postTime: Long,
    // 诊断字段：解析器一律不读，只用于真机取证
    val flags: Int,           // Notification.flags 原始位
    val group: String?,
    val groupKey: String?,
    val channelId: String?,   // API 26+
    // 业务字段：以下文本全部允许为空
    val title: String?,
    val text: String?,
    val subText: String?,
    val bigText: String?,
    val summaryText: String?, // Notification.EXTRA_SUMMARY_TEXT
    val infoText: String?,    // Notification.EXTRA_INFO_TEXT
    val template: String?,    // Notification.EXTRA_TEMPLATE
    val textLines: List<String>,
    val extras: Map<String, String>,  // 仅本机调试可见
) {
    val isGroupSummary: Boolean   // = flags and 0x200
    val searchableText: String
}
```

**字段分三类，这条边界不能破**：业务字段供解析器读；诊断字段（flags/group/groupKey/channelId）
只用于取证，**解析器不读**；`extras` 只在本机调试时记录。
这样「为了采证据」不会顺带改变任何一笔账的结果。

---

## 3. 已完成的功能

- **通知监听服务** `WeChatNotificationListenerService`
  - 接收通知 → 提取为 `NotificationData` → 交给解析器与调试日志
  - 只处理允许列表 `PAYMENT_SOURCE_PACKAGES` 内的包名（当前只有 `com.tencent.mm`）
  - 服务连接/断开时写系统事件到调试日志，便于确认链路存活
  - 记账由「自动记账开关」+「微信支付监听」控制，**与「调试模式」无关**——调试模式只管日志
  - 自身不含解析规则：金额和商户的判断全部在 `PaymentNotificationParser` 里

- **支付通知解析**（0.3.0 模块化，见第 25 节）
  - `ParserRegistry` 按包名分派到 `WeChatParser`；**加渠道只改两处**（实现 + 注册一行）
  - `WeChatParser` 只识别已确认的那一种格式（`title = 微信支付`、`text = [N条]微信支付: 已支付¥X.XX`）
  - 结果统一为 `ParseResult`：`Success` / `NeedsReview` / `Ignore` / `Unknown`，各带 `parserId` / `parserVersion` / `reason`
  - 金额用 `BigDecimal`，禁止 Float/Double
  - **商户名恒为 null**：通知里没有这个信息（见第 4 节）
  - **方向不默认**：判不出收支就不判（参考项目这里默认按支出，会把退款记成新支出）
  - 21 个单元测试（`WeChatParserTest` 15 + `ParserRegistryTest` 6）

- **待确认账单**（0.4.0 新增，见第 26 节）
  - 解析不完整的通知（`ParseResult.NeedsReview`）落 `pending_transactions` 表，**进程被杀也保留**
  - 不进正式账单、**不计入任何汇总**，用户确认后才转为正式账单
  - 待确认页可改金额 / 交易类型 / 商户，也可忽略；金额与方向读不出时存 null，界面显示「金额未读出」
  - 首页有入口卡片显示待确认数量

- **交易落库** `TransactionRepository` / `TransactionEntity`
  - 识别到的支付写入 `transactions` 表，金额以字符串存储（不经浮点）
  - `fingerprint` 唯一索引抑制**字段完全相同**的通知重复入账
  - **账单页已展示**，支持分类、金额、商户编辑与删除

- **通知提取** `NotificationExtractor`
  - 提取 title / text / subText / bigText / summaryText / infoText / template / textLines / 完整 extras
  - 另提取诊断字段 flags / group / groupKey / channelId（**解析器不读**，只用于真机取证）
  - 逐键异常保护：跨进程 Parcelable 反序列化失败不会导致整条通知丢失
  - extras 快照限制 40 条、单值 300 字符，避免存储膨胀

- **通知归一化** `NotificationNormalizer`（0.3.0 新增）
  - 全角数字/冒号转半角、`￥`→`¥`、空白压缩、剥 `[N条]` 前缀并把 N 记进 `normalized.aggregatedCount`
  - 只整理表达形式，不制造业务信息；**刻意不做 `＄`→`¥`**（会把美元金额静默变成人民币）
  - 12 个单元测试

- **诊断与日志策略**（0.4.0 新增）
  - `DiagnosticEvent`：15 个诊断事件类型，标题写进数据库并显示给用户（是契约，不是实现细节）
  - `LogPolicy`：Debug 打事件+堆栈，**Release 只打事件与异常类名**，不打堆栈
  - 审计结论：全项目 6 处 `Log.*`，**没有一处打印通知正文/金额/商户**

- **通知处理编排** `NotificationProcessor`（0.2.1 新增，0.3.0 接入归一化）
  - 日志、记账、诊断事件三条链路**各自失败各自留痕**，任一异常不吞掉其它
  - 未命中支付关键词的通知不保存内容，只记结构（隐私边界）

- **通知授权入口与状态检测**
  - 首页/设置页显示「已授权 / 未授权」
  - 一键跳转系统通知使用权设置页（带 ROM 兼容的候选 Intent 降级链）
  - 每次 `ON_RESUME` 重新读取 `Settings.Secure`，用户授权后返回 App 自动刷新

- **调试日志**（Room 持久化）
  - 记录微信通知原文，最多保留 300 条（自动 trim）
  - fingerprint 唯一索引抑制重复回调写入
  - 卡片可展开查看全部字段，字段缺失显式显示「（空）」
  - 「复制日志」导出纯文本到剪贴板，便于回传
  - 「清空日志」

- **设置页**
  - 通知访问权限状态 + 跳转
  - 自动记账开关（总开关）
  - 微信支付监听开关
  - 调试模式开关
  - 记录全部微信通知开关
  - 清空所有本地数据（确认弹窗）

- **首页**
  - 通知监听状态卡片
  - 今日捕获通知数 / 疑似支付数
  - 最近捕获 5 条
  - 当前阶段说明卡片

- **账单页**
  - 本月支出 / 今日支出汇总。金额在 Kotlin 里用 `BigDecimal` 累加——金额以字符串落库，SQL 的 `SUM` 对它无效
  - 汇总**始终基于全部交易，不受筛选影响**：筛选只是看账的方式，不是改账
  - 按日期分组的交易列表，每组带当天合计
  - 每行：金额 + 时间 + 分类芯片；点开可见通知原文、商户、来源包名、指纹
  - 筛选：全部 / 待处理（未分类的，加上有推测但还没确认的）
  - 点分类芯片可改分类、也可清除；推测态旁边有「确认」按钮，一键确认

- **分类建议与学习** `TransactionClassifier` + `category_rules` 表
  - 写入交易时算一次分类建议，之后不再回溯——否则用户新教一条规则，历史账目会集体改分类，那不是学习是篡改
  - 优先级：用户教过的规则（精确金额 + 时段）> 内置启发式 > 不给建议
  - 规则命中 → 标为「规则推测」；内置启发式命中 → 标为「推测」。只有逐笔确认才算已确认，旧版来源不明的数据标为「旧版待复核」
  - 用户改分类时只有明确勾选学习，才写「金额 + 时段 → 分类」规则；一键确认默认不学习
  - **清除分类不写规则**——撤销不是一条「以后都这样」的指引
  - 内置启发式刻意只放高置信度条目（2–3 元 → 交通；中午且 ≤ 100 元 → 餐饮）：宁可漏给建议（落到「未分类」等用户补），也不给大概率错的分类，因为错的分类既污染统计，又容易被顺手确认成一条长期生效的错误规则

- **底部导航**：首页 / 账单 / 统计 / 设置
  - 统计页显示按月总额、已确认分类金额与占比、待确认和未分类金额，支持切月

---

## 4. 第一阶段测试结果

阶段一的目标是**确认微信支付通知的实际格式**，但由于无法在模拟器上安装真实的 `com.tencent.mm`，目前在模拟器上完成的是**链路验证**，真实通知格式仍待真机获取。

### 已在 Android 模拟器上完成的端到端验证

环境：AVD `autoledger_test`（Pixel 6 / Android 14 / google_apis x86_64），WHPX 加速。

| 验证项 | 结果 |
|---|---|
| APK 安装与冷启动 | 通过，无崩溃，进程存活 |
| 首页 UI 渲染 | 通过，导航栏 / 卡片 / 空状态均正常 |
| 通知授权状态检测（未授权态） | 通过，显示「未授权」 |
| `adb shell cmd notification allow_listener` 授权后 | 通过，系统写入 `enabled_notification_listeners` 的格式与 `NotificationAccess.isGranted()` 的解析逻辑吻合 |
| `ON_RESUME` 自动刷新 | 通过，授权后返回 App 状态自动翻转为「已授权」 |
| 监听服务连接 | 通过，logcat 输出 `AutoLedgerListener: 通知监听已连接` |
| 通知接收与 extras 提取 | 通过，`template` 正确读到 `android.app.Notification$BigTextStyle` |
| 关键词标记 | 通过，2 条含「微信支付/支付成功/付款」的被标记为**疑似支付**，1 条普通聊天标记为**普通通知** |
| Room 入库与 Flow 回流 UI | 通过，首页计数与列表正确 |
| 明细展开 | 通过，title/text/subText/bigText/template/textLines/extras/fingerprint 全部渲染 |
| 「复制日志」 | 通过，Toast 提示「已复制 4 条日志」 |
| 允许列表过滤（反向验证） | 通过，用最终 APK 复测：非允许列表来源的通知被丢弃，计数保持为 1（仅系统事件） |

### 2026-09-22：拿到第一个真实样本（真机）

样本原文存于 `samples/2026-09-22-wechat-pay-9.00.txt`。上面那 4 个问题现在有了答案：

| 问题 | 答案 |
|---|---|
| 1. 金额在哪个字段 | **在 `text`**。完整文本 `[11条]微信支付: 已支付¥9.00`，金额格式为 `¥` + 两位小数 |
| 2. 是否包含商户名 | **不包含。** 整条通知只有「微信支付」和金额，没有任何商户信息 |
| 3. 文本格式 | `[N条]微信支付: 已支付¥X.XX`；`title` 恒为「微信支付」 |
| 4. 各场景是否一致 | **未知**，只有一笔样本，且该笔的支付场景未记录 |

其他关键观察：

- **`[N条]` 前缀是变量，解析前必须剥离。** 现有样本是 `[11条]`。但 N 的含义尚未确定——可能是「微信支付」会话的未读数，也可能是多笔交易被聚合的通知数。**这两种解释的后果完全不同**，见第 8 节
- **`template` 为空**，不是 BigTextStyle；`bigText` / `textLines` / `subText` 全部为空
- **`extras` 里没有任何微信自定义键**，只有标准 Android 键。可用信息只有 `android.title` 和 `android.text` 两个字段——即中文文本本身，没有结构化字段可依赖
- `notificationId = -656511598`，`notificationKey = 0|com.tencent.mm|-656511598|null|10310`。id 在多笔支付间是否恒定尚待验证，这直接决定去重策略
- 该笔命中了「微信支付 / 支付 / 已支付」三个关键词，说明关键词闸门没有误滤掉真实支付通知

### 由此暴露的产品级问题：通知里没有商户名（2026-09-22 已确认）

第 1 节把「根据商户名称自动归类」写成了核心功能，第 10 节阶段四的分类优先级（用户自定义规则 > 历史商户规则 > 内置关键词 > 其他）也全部建立在商户名之上。

**真实的微信支付通知里没有商户名，而且这不是转账场景的特例**——经确认，样本那一笔就是**扫商户码付款**，通知同样只有「微信支付」和金额。这不是解析技巧能绕过的：通知文本里就是没有这个信息。

后果是**阶段四按原设计无法成立**。可能的走向（属于产品决策，不是实现细节）：

- 退化为「自动记金额和时间，分类由用户手动补」——仍比全手动录入省事，但失去了「自动归类」这个卖点
- 在账单页提供手动补录商户与分类（阶段五本来就有修改入口）
- 另找数据源——注意第 1 节的硬约束禁止 Hook 微信或读取微信数据库，合法途径只剩用户手动导入账单

**一个还没查清的层次：通知里没有 ≠ 微信里没有。**

App 只能看到通知，而通知里确实没有商户名。但**「微信支付的聊天消息本身」有没有，还没验证过**——这两件事不一样，通知可能是被截短的摘要。

待做的验证（**用户自己能做，不用麻烦朋友**）：打开微信（PC 版或手机版都行），进「微信支付」会话，翻一笔**自己付出去**的记录，看消息完整内容里有没有商户名字样（"收款方：XXX"、"向 XXX 付款"）。注意收款消息的格式可能与付款不同，要看的是付款那种。

三种结果对应三条路：

1. **消息里有商户名** → 说明是通知把它截掉了。通知这条路仍然拿不到，但说明信息存在于可合法访问的位置，值得再找入口
2. **消息里也没有** → 商户名只存在于微信支付的**账单**里，通知和消息都没有，通知这条路彻底走不通，第 17 节的金额 + 时段方案就是约束内的上限
3. 顺带排掉 `[11条]` 未读摘要的假设：让朋友把未读读完再付一笔，如果通知文本变成不带前缀的同样内容，就说明前缀与消息内容无关

**其他可能的商户名来源（已分析，均不可行或代价过高）：**

- **微信支付账单导出** —— 微信官方功能，**确实带商户名**。合法可靠，但必须手动操作、有延迟（当天不一定出得来），会失去「自动记账」这个卖点。可作为「定期导入补全商户名」的辅助功能考虑
- **银行短信 / 信用卡推送** —— 大概率无效。银行短信通常只写「财付通」或「微信支付」这个**收单方**，不写具体商户
- **无障碍服务读屏** —— 技术上能做到，但代价极大（该服务能读到屏幕上的一切）。
  **这条约束在 2026-09-24（第 27 节）被用户主动放开了一半**：现在有一条**只读**的
  无障碍通道（只读文本、不点击、不做手势、不截屏、包名只限微信与支付宝），
  用于补通知里缺的商户与金额。见第 1 节的 2026-10-03 补记。**模拟点击那条仍然禁止。**

### 尚无答案的问题（2026-09-22）

1. `[N条]` 的 N 是未读数还是交易聚合数？**连续做两笔支付**即可区分
2. `notificationId` 在多笔支付间是否恒定？同一次测试即可观察
3. 其他场景的格式：扫码付给商户、付款码、小程序支付、转账、收款、退款、零钱提现
4. 带前导零的小额金额怎么写：`¥0.01`、`¥0.10`——影响金额正则的边界
5. 是否存在任何场景会带商户名

---

## 5. 当前 APK 路径

```
D:\autoledger\app\build\outputs\apk\debug\app-debug.apk
```

- **交付包**：`dist/误解记账_v0.6.5_12_20261003-121404.apk`（唯一命名副本，`dist/` 不进版本库）
- 大小：19,794,260 字节；版本 **0.6.5 / versionCode 12** / Room v15（schema 未动）
- 签名：debug key，APK Signature Scheme v2（签名证书 SHA-256 `eb18079d…b05615`，与 0.6.3 同一把 debug key，
  可直接覆盖安装）
- 交付包 SHA256：`D677CE1076A0069398BD8219EFCB33A5F7A04A156316E4441F9AEAA722FB304E`
- 内部产物 `app/build/outputs/apk/debug/app-debug.apk` 与交付包**字节相同**（脚本只是复制 + 改名）；
  `aapt dump badging` 读到的 `versionName='0.6.5' versionCode='12'` 就是交付包内的元数据

打包方式（每轮交付递增版本后再跑，脚本**不改版本文件**）：

```powershell
powershell -ExecutionPolicy Bypass -File tools\package-apk.ps1
```

脚本从 **APK 本身**（aapt）读版本号命名，所以文件名与包内元数据一定一致；同时写出
`dist/交付说明_<时间>.txt`（名称/版本/大小/SHA256/安装命令）。

> 注意：每次重新构建哈希都会变化，此哈希仅对应本文档最后更新时的构建产物。
> **版本必须能区分新旧安装包**：`versionCode` 每轮交付递增；同一 versionCode 再次打包时，
> 设置 →「关于」与日志导出头里的 `BuildConfig.BUILD_TIME_MILLIS` 仍能分辨是哪一次打包。

**当前 APK 为 0.6.5 开发版本（Room v15，本轮无 schema 变化）。** 在 0.6.4 基础上补齐
**微信转账详情页**：通知已经产生空金额转账、完成详情页又唯一补出金额时，两份证据合并并直接
生成正式 `TRANSFER` 账单；通知未到但详情页含完成状态、金额和显式交易时间时，生成一条
`TRANSFER` 待确认补记。转账对象和转账单号参与页面身份，
失败 / 待接收页面不会独立生成补记。相邻同额账单只在一分钟内且候选唯一时才关联；一条通知
不会批量删除多条同额页面补记。正常支付页里的「申请退款 / 扫码退款」说明不再被当成已退款。
0.6.4 的页面调度、监听状态、日志导出与个人扫码付款修复全部保留。真实微信节点树仍需真机验收，
详见第 39 节。

构建命令：

```powershell
$env:JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot"
$env:ANDROID_HOME="C:\Android\Sdk"
cd D:\autoledger
.\gradlew.bat assembleDebug
```

安装命令：

```powershell
C:\Android\Sdk\platform-tools\adb.exe install -r D:\autoledger\app\build\outputs\apk\debug\app-debug.apk
```

---

## 6. 已验证 vs 未验证

### 已验证（有构建产物、模拟器或真机实测支撑）

**2026-10-03（交付包 0.6.5/12）**：围绕“微信转账不能记录”补齐 0.6.4 尚未完成的闭环。

- 完整转账详情页可读出金额（含 `-0.10` 裸小数）、明确对象、转账时间、转账单号和状态；
  通知已有空金额转账且对象唯一对应时，详情页完成态直接生成正式 `TRANSFER` 账单并清掉待确认；
  通知缺席时按页面身份生成 `TRANSFER` 待确认补记。
- 无完成状态的金额页只能补一条通知已经证明存在的转账，不会独立造账；失败转账不补、不生成。
- 多条空金额转账并存时不再挑“最近一条”；对象不一致不回退到其他人。候选无法唯一确定时保留原待确认并写诊断。
- 页面与正式账单只在同额、同方向、一分钟内且候选唯一时关联；五分钟窗口仍只用于找候选，
  不再直接当作同一笔身份。一条通知只会收掉唯一对应的页面补记，不批量删除同额转账。
- `退款成功 / 已退款 / 已退回` 等仍识别为退款；正常支付页里的“申请退款”“扫码退款”只是服务说明，
  不再让整页被拒绝。
- JVM **671**（0 失败、2 跳过）；专用 Android 14 模拟器 instrumentation **126**
  （0 失败、2 个外部账单样本跳过）；lint 与 `assembleDebug` 成功。
- 以上验证覆盖合成页面、纯逻辑、仓库与真实 Room/设备测试；真实微信转账页面节点树和 ColorOS
  通知投递仍待真机验收，不能写成已经通过。

**2026-10-03（交付包 0.6.4/11）**：起因是 2026-10-02 的两份真机调试日志与一张付款截图——
一笔 12.00 与一笔 0.10 的个人扫码付款都没记账，页面日志只读到「微信支付 + 进度条」。
逐条先复现、再改、再验（第 38 节）。

- **个人扫码付款详情页**：先写出**会失败的回归用例**（`WeChatQrPaymentPageTest` 14 条，
  改前 9 条失败，其中核心那条正是「整页有『转账时间 / 转账单号』就拒绝」）。
  改后合成页面读出 金额 12.00 / 方向 EXPENSE / 收款对象「收款人甲」/ 交易时间
  2026-10-02 21:00:43 / 单号（`转账单号`）/ 状态 COMPLETED；`-0.10` 前导零变体、标签与值
  分处两节点的布局、主金额与「优惠 ¥2.00」「零钱余额 ¥1,234.56」共存、手机号不当金额，都有用例。
  **类型边界同时被钉住**：普通转账 / 红包 / 退款 / 收款页返回 null（改前退款页会被当成一笔支出），
  失败与待支付保持各自的 `PageStatus`。
- **读取调度**：`PageReadGateTest` 用**可控时钟**重放「一次渲染连发多个事件」的时序，
  断言第一次读取立刻发生、**最后一次更新在限流窗口过去后被读掉**（改前是被丢弃）、
  持续变化时总次数停在配额内（≤6 次 / 15 秒）。
- **页面状态**：`PageReadClassifierTest` 10 条把真机日志里的三种「读不到内容」拆开——
  根节点没出现 / 窗口在但无文字 / 只有加载内容；并断言「页面上另有进度控件时不得忽略整页」。
- **同额不同交易与方向**（真实 Room + 合成页面）：页面证据只补**同额同向**账单的商户、
  不新增待确认；**已有账单且页面读不出商户时不再生成一条虚假的待确认补记**（本轮修掉的静默错账）；
  反复打开同一详情只留一条补记（页身份 = 交易单号）；同额不同时间各留一条；
  同额**反向**的账单不会收掉这条支出补记。
- **采集状态与重绑**：`ServiceStatusTextTest` / `NotificationRebindPolicyTest` 钉住
  「每一项都带时间」「没有通知回调不代表断开」「一个时间窗内最多 3 次、退避递增、窗口过后重新计数」。
  `DiagnosticSinkTest` 钉住「连续 3 次写入失败进入冷却、冷却期内不再尝试写库」——
  数据库不可用时不会出现「写诊断失败 → 记一条失败诊断 → 又失败」的递归。
- **导出**：`DebugLogExportFileTest` 新增合并行的重复次数 / 首次 / 最后、旧行无记录时如实说明、
  来源与阶段与结果、以及文件头的采集状态块。既有的 20 条一致性快照用例（201 / 301 / 400·401 /
  5,000 / **10,000 条**、导出期间新增 / 更新 / 合并 / 清理 / 清空、分页边界、截断、失败、取消）
  全部继续通过，**头尾计数一致**这一契约未变。
- JVM **658**（0 失败、2 跳过）；instrumentation **126**（0 失败、2 个外部样本跳过）；
  lint **0 error / 56 warning**（与基线同量级）；`assembleDebug` 成功。
- 模拟器实测（截图与导出文件见 `docs/verification/2026-10-03/`）：
  0.6.3(10) 覆盖安装到本包后 `user_version` 仍为 **15**、账单 / 待确认 / 日志各保留 1 条、进程存活、
  `AndroidRuntime` 无输出；**再用交付包覆盖一次同样通过**；
  设置 →「关于」显示 **误解记账 0.6.4（内部版本 11）**，构建时间与导出头里的
  `BuildConfig.BUILD_TIME_MILLIS` 是同一个值；设置页新增的「采集状态」卡片正确显示
  未授权 / 尚未观测到连接 / 各项「从未」；设备上完整走通「导出日志 → 选择保存位置 → 已保存」，
  导出的文件头含采集状态块、每条记录含重复次数与首末时间，尾部「实际导出条数：1」与快照一致。
  **这些是模拟器结论，不等于 OPPO 真机的通知投递与真实微信页面节点树已通过。**

**2026-09-30（交付包 0.6.3/10）**：本轮修掉独立检查发现的三个缺陷，逐条先用测试复现、再改、再验完整流程。

- **权益到账不再当收入**：合成边界用例 `已到账5元优惠券，今晚失效`（改前 Success/INCOME/5.00）、
  `你已领取5元红包，今晚失效`（改前 NeedsReview/INCOME/5.00）在**解析器层与完整管线 + 真实 Room** 上
  都变成 Ignore（`BENEFIT_FILTERED`）——不写 `transactions`、也不写 `pending_transactions`；
  `你有淘宝闪购5元红包今晚失效`、`59元/年起…`、`昨日银行卡有支出，点此去查明细`、`点餐用上，还能省一笔`
  继续 Ignore；真实现金到账（`支付宝到账 ¥50.00`、`你的账户到账 50.00元`、`红包到账，余额增加50.00元`）
  与四条支出回归（43.00 / 50.95 / 12.70 / 3.50 免密）照旧入账；`支付宝到账 ¥50.00` 判为收入。
  旧待确认「重新识别」对这两类消息给出「应忽略」，与单条通知同一条规则。
- **支付宝页面按字段关系选金额**：合成页面节点
  `付款成功 / -43.00 / 商户：铁路售票测试商户 / 优惠 ¥5.00 / 交易时间 2026-09-29 17:47:17`
  从**改前的 5.00** 变成 **43.00 / EXPENSE**；主金额带符号而其他金额不带符号、主金额与优惠与余额都带符号、
  标签与值分处两个节点（同行 / 父节点 / 下一个兄弟）、`text` 与 `contentDescription` 重复表达、
  多个无法确定关系的候选（→ `AMOUNT_AMBIGUOUS`）、字段冲突（→ `AMOUNT_AMBIGUOUS`）、
  只有原价与优惠（→ 认不出）七种组合都有测试。
  下游在**真实 Room** 上验证：页面证据 43.00 关联到 43.00 那笔、同窗口的 5.00 账单一字未动、
  没有对应账单时生成的待确认补记是 **43.00**（不是 5.00）。
- **日志导出一致性快照**：`DebugLogRepository.snapshot` 在**一个数据库事务内**固定筛选范围内的记录与内容；
  导出只输出这份快照。真实 Room 上 20 条用例覆盖：201 / 301 / 400·401 / 5,000 / **10,000（生产上限）** 条、
  导出期间**新增**（快照后 + 每组之前）、**更新**（阶段 + 重复计数）、**合并**（同指纹重投走仓库真实路径）、
  **清理**（保留上限压到 600/800 触发真实 trim）、**整表清空**、分页边界两侧同时改动、筛选口径
  （来源 / 来源+识别结果 / 时间半开区间）、长字段截断、写入失败、中途取消、不选位置、建不出快照。
  断言方式改成「回读文件里每个 id 的**全部字段内容**与快照逐条比对」，**取消**了旧的
  「子集」「头尾都在的记录没丢」「尾部数量等于实际输出数量」三条弱断言。
  模拟器实测 **10,000 条 1.97 秒写出 6,814,705 字节；5,000 条同量级**。
- JVM **605**（0 失败、2 跳过）；instrumentation **119**（0 失败、2 跳过，其中 `DebugLogExportFileDbTest`
  20 项）；lint **0 error / 56 warning**；`assembleDebug` 成功。
- 模拟器实测（截图见 `docs/verification/2026-09-30/`）：
  0.6.2(9) 覆盖安装到本包后 `PRAGMA user_version` 仍为 **15**、库文件保留、进程存活、`AndroidRuntime` 无输出；
  设置 →「关于」显示 **误解记账 0.6.3（内部版本 10）** 与构建时间 `2026-09-30 08:41:52`
  （与日志导出头里的 `BuildConfig.BUILD_TIME_MILLIS` 是同一个值）；
  导出文件头含「快照时间 / 快照记录数」，尾部含「实际导出条数 / 导出完成：是」（格式由单元测试逐字锁住）。
  **这些是模拟器与单元测试结论，不等于 OPPO 真机支付或真实支付宝页面已通过。**

**2026-09-29 第三轮（交付包 0.6.2/9）**：新增支付宝 `你有一笔{金额}元的支出` 句式回归
（43.00 / 50.95 / 12.70 三条样本在**完整管线 + 真实 Room** 上各入一笔，无商户不进待确认）；
红包权益提醒（`你有淘宝闪购5元红包今晚失效`）在管线级既不入账也不进待确认；真机 3.50 免密样本
仍带商户；通知侧商户提取按「句式 → 同字段标签 → 全通知唯一标签」取，渠道名/包名不当商户；
`AlipayRules.transactions` 的同额去重改为「金额+商户+是否被拦」；微信与支付宝**页面**读取
（含支付宝付款成功页 / 账单详情页，13 条合成树测试）共用一条补全路径；日志导出在真实 Room 上
验证 201 / 301 / 5,000 条（5,000 条实测 2.3 秒）与并发写入清理、截断标记、失败与取消。
JVM **585**（0 失败、2 跳过）；instrumentation **105**（0 失败、2 跳过）；lint **0 error / 56 warning**；
`assembleDebug` 成功。模拟器实测：0.6.1(8) 覆盖升级到本包后 `user_version` 15、账单与日志保留；
设置「关于」显示 0.6.2（内部版本 9）；日志导出头显示同一版本与构建时间，尾部实际条数与写入数一致。
**这些是模拟器与单元测试结论，不等于 OPPO 真机支付已通过。**

**2026-09-29 第二轮（自动识别与日志体系）**：支付宝 v4 解析器把「你有一笔12.70元的支出，
领最高2.7元满5元提现」记为支出 12.70（推广金额不参与判断）；`59元/年起` 报价、
`点餐用上，还能省一笔`、`昨日银行卡有支出，点此去查明细` 全部 Ignore 且原因码互相区分；
旧待确认在模拟器上「重新识别」→ 12.70 归入可补全、两条广告归入可忽略、原卡片保持不动；
日志页四个计数（总数/筛选/已加载/导出实际条数）各自独立，按处理过程分组、相同内容合并计数；
导出文件在模拟器真实写出并回读核对（头部 0.6.1(8)+解析器版本+开关，尾部「实际导出条数：6」）；
v14→v15 真实覆盖升级（老日志与账单保留、新列取默认值、firstSeenAt 由 createdAt 回填）。
JVM 560（0 失败、2 跳过）；instrumentation 93 项（0 失败、2 已知跳过）；lint 0 error / 56 warning；
`assembleDebug` 成功。**以上是模拟器与单元测试结论，不等于 OPPO 真机支付已通过。**

**2026-09-29 商户字段与支付宝噪声**：明细行把分类色块与商户分开显示（`[餐] 麦当劳` / `[账] 待补充商户`），长店名省略而不挤金额，展开详情显示「商户 / 来源 微信」；编辑弹窗里真实清空商户后 `merchantEditedByUser=1`、行回到占位文案且分类保留。新增 `MerchantEvidenceStore` 让「页面先到」的商户在通知入账时被认领（JVM + 真实 Room 双覆盖）。支付宝两条截图样本在完整管线 + 真实 Room 上既不生成账单也不生成待确认，免密模板仍照旧入账。Room **v13→v14** 用 worktree 构建的 v13 APK 在模拟器真实覆盖升级验证（老账保留、新列全 0）。JVM 488、instrumentation 77（0 失败、2 外部样本跳过）、lint 0 error / 56 warning、assembleDebug 成功；界面截图见 `docs/verification/2026-09-29/`。

**2026-09-28 自动记账权限收口**：删除 `AppSettings.enhancedRecognitionEnabled`、DataStore 的 `enhanced_recognition_enabled` 读取/写入及 `basic_mode_notice_seen`；系统 AccessibilityService 启用状态成为增强识别唯一能力状态。产品状态收口为 `READY / PERMISSION_INCOMPLETE`，App 内不再出现 BASIC/FULL 或第二个增强识别 Switch。Android 14 模拟器实测两项权限 ON_RESUME 即时刷新、撤销无障碍后保留自动记账意愿并显示未完整、重新授权后自动恢复；通知行进入 `NotificationAccessSettingsActivity`，无障碍行走 `AccessibilitySettingsActivity` fallback。JVM 445 个全绿；instrumentation XML 72 个（0 失败、2 个外部样本跳过）；lint 0 error / 56 warning；assembleDebug 成功。通知/转账路径未按增强识别状态分叉，既有微信转账待确认、支付宝、银行及通知管线回归全绿。

**2026-09-26 0.6.0 当前验收**：293个JVM测试、31个Android instrumentation测试全部通过、0失败0跳过；包含真实格式微信XLSX158笔、支付宝GB18030 CSV12笔的解析与隔离内存库写入、重复导入、完整备份空库恢复、失败回滚、Room10→11及1→11迁移。模拟器实际SAF选文件预览通过；另用两笔人工数据确认导入、重复跳过、CSV导出、PNG相册保存/系统分享、备份合并恢复。APK内无样本文件。详见`docs/development/DATA_PORTABILITY_REPORT.md`和`docs/verification/2026-09-26-portability/results.json`。

**本轮未验证**：OPPO真机本版本文件选择与大文件内存表现、Android26–28保存文件交互、其他记账软件真实导出文件；旧.xls、密码加密Excel及账单外层ZIP不支持。下方早期验证记录保留其历史时间和版本含义。

**2026-09-24 UI 重构第一阶段**：最终 APK (第 5 节新哈希) 在 Pixel 6 模拟器安装、启动；明细行点击及底栏切换后进程存活，最近 AndroidRuntime:E 无输出。初稿和两轮校准的 432×960 截图见第 28 节；这只验证界面，不代表真实微信通知或预警已通过。

**2026-09-23 0.4.0 新增**：93 个 JVM 测试通过；10 个 instrumentation 测试通过（4 通知管线 + 4 Room 迁移 +
2 待确认持久化）；从 `bcfd299` 用 worktree 构建 v5 APK 并在模拟器建库后，覆盖安装 0.4.0，
`user_version` 由 5 变为 6、老账单保留且 `transactionType` 为 `EXPENSE`（推定值）、`pending_transactions`
表存在、无崩溃；待确认页与确认对话框已在模拟器截图核对（`docs/verification/2026-09-23-pending/`）。
**这不等于真实微信或 OPPO 投递已通过。**

**2026-09-23 0.3.0 新增**：71 个 JVM 测试通过；6 个 instrumentation 测试通过（3 通知管线 + 3 Room 迁移）；
从 0.2.1 提交 `10c8734` 用 worktree 构建 v4 APK 并在模拟器建库，覆盖安装 0.3.0 后 `user_version` 由 4 变为 5、
`debug_notification` 9 个新列齐全、`AndroidRuntime` 无输出、进程存活。**这不等于真实微信或 OPPO 投递已通过**，详见第 24 节。

**2026-09-23 新增**：0.2.1 的 51 个 JVM 测试通过，模拟器真实 Room 通知处理链测试通过，原文保留与诊断计数实测通过；不等于 OPPO 实际回调投递验证。0.2.0 真机只留下连接事件，根因仍待查，详见第 23 节。

**最新 0.2.0 验证**：41 个 JVM 测试通过；Room 3→4 从旧版构建覆盖升级成功、数据保留；并已从初始提交 `70a0e6f` 构建真实 v1 APK，在模拟器上一次性覆盖升级到当前 v4，完整 1→4 迁移链通过。规则查看/删除、显式学习、旧版待复核、月统计、金额/商户编辑、删除账单、清空全部本地数据均在模拟器操作并核对数据库。证据及截图见 `docs/verification/验证记录.md`；1→4 证据见本节及第 22 节。下列 1→2、2→3 与早期行为是历史验证记录。

- 项目可真实编译，零 error 零 warning
- APK 签名有效（v2 scheme），清单正确声明 `WeChatNotificationListenerService` 及其 `BIND_NOTIFICATION_LISTENER_SERVICE` 权限
- App 在 Android 14 上启动无崩溃
- Compose + Room + DataStore + Navigation 全链路正常
- 通知使用权检测逻辑与系统真实写入格式一致
- 通知接收 → extras 提取 → 关键词标记 → Room 入库 → UI 渲染 全链路
- 允许列表过滤生效（反向验证）
- **真实 `com.tencent.mm` 通知可在真机被捕获**（2026-09-22 朋友代测）← 原为未验证项
- **微信支付通知的金额位置与文本格式**（见第 4 节）← 原为未验证项
- **关键词闸门没有误滤掉这笔真实支付**：该笔命中「微信支付 / 支付 / 已支付」← 原为未验证项
- **Room 1 → 2 迁移**（2026-09-22）：先装 v1 建库再覆盖装 v2，`user_version` 正确变为 2、`transactions` 表与索引齐全、Room 身份哈希校验通过、无崩溃
- **Room 2 → 3 迁移**（2026-09-22）：从旧 commit 构建出 v2 APK，装 v2 建库后再覆盖装 v3，`user_version` 变 3、`category_rules` 表与三个索引齐全、`userConfirmed` 的 `DEFAULT 0` 与 Room 预期一致、无崩溃。这个默认值是本次最容易踩的坑——Room 会把实际默认值和预期默认值逐列比对，写错就崩
- **Room 1 → 4 完整迁移链**（2026-09-22）：从 `70a0e6f` 的 v1 APK 建库，先确认 `PRAGMA user_version = 1`，再用当前 0.2.0 APK 原地覆盖；启动后 `user_version = 4`。表 `debug_notification`、`transactions`、`category_rules` 全部存在；索引 `index_transactions_fingerprint`、`index_transactions_occurredAt`、`index_category_rules_amountText_timeBucket` 全部存在；进程 PID 6678 存活；测试前清空 logcat 后，`AndroidRuntime` 错误输出为空，因此没有观察到 `IllegalStateException`。主工作区 APK 在 worktree 构建前后 SHA256 都保持 `73C5DC4AFBB3177FFF5E27EF8D12E5FDC0D14722061D06BF1FF495DE12620843`。
- **账单页的渲染与金额汇总**（2026-09-22）：往数据库插入跨日期、跨月的交易，实测本月/今日汇总、按日分组、当天合计、展开明细全部正确
- **分类界面与学习闭环**（2026-09-22 模拟器实测）：三种分类状态（未分类 / 推测 / 已确认）视觉上区分正确；「待处理」筛选与计数正确，且汇总不受筛选影响；点分类芯片选「购物」后，该笔变为已确认，并写入一条 `(9.00, EVENING) → SHOPPING` 规则

### 未验证

- **支付宝/微信真实页面的 UI 树**（2026-09-29 第三轮）：支付宝付款成功页与账单详情页的提取器
  只有**合成节点树**测试，未编造任何 viewId；真机标签文案（`商户`/`收款方`/`交易类型` 等）、
  金额是否带 `¥`、页面是否总有显式方向词都要靠 Debug 转储取样本后校准。
- **红包权益规则的召回面**：目前覆盖「权益词 + 无完成态证据」，真机上是否还有别的权益写法
  （如「待领取」「已发放到卡包」）没有样本；`BENEFIT_FILTERED` 这一原因码就是为观察它准备的。
- **日志导出 >5,000 条**：只验到 5,000；生产上限 10,000 条未实测（实现把行攒在内存里分组，
  极端长字段下的内存峰值是既有取舍）。
- **支付宝 v4 句式白名单在真机上的命中率**（2026-09-29 第二轮）：两条句式都来自样本/截图，
  但真机推送的字段分布（title 是否含句式、是否走 textLines）没有实测；`UNSUPPORTED_TEMPLATE`
  这条诊断就是为它准备的。
- **聚合子通知的有上限重试在真机上是否够用**：400ms×2 是按「摘要先于子通知投递」的推断设的，
  没有真机证据；不够会走「摘要自身再解析一次」的兜底，但值得观察 `GROUP_SUMMARY_*` 的分布。
- **日志导出在真实大日志（数千条）与导出期间持续写入下的表现**：单元测试用 901 行模拟了
  OFFSET 平移，模拟器验证用的是 6 条；真机长时间日志未测。
- **微信支付结果页的真实 UI 树**（2026-09-29 起）：商户提取改成按证据分档 + 结构合并，但仍只有合成树单测。
  分档规则、门店后缀合并、显式标签、旧页面时间戳都按「认不出就不补」设计，**不等于真机兼容**；
  真机需要的是 `ACCESSIBILITY_DUMP` 转储出来的第一份真实节点树。
- **支付宝噪声规则的真机投递**（2026-09-29）：两条截图样本在管线与解析器层已证明为 Ignore，
  但没有在真机上重跑一次支付宝推送来确认设备端行为；`点餐用上，还能省一笔` 在 v1 进待确认时读到的
  完整字段（title）仍未知。
- **`merchantEditedByUser` 的真机行为**（2026-09-29）：模拟器上验证了「清空 → 置 1 → 不再被补」，
  但「支付结果页读到商户 + 用户在 App 里清空过」这个组合仍需真机才能同时满足。
- **`[N条]` 前缀的语义**（未读数还是交易聚合）——决定「连做多笔会不会丢账」
- **`notificationId` 在多笔支付间是否恒定**——决定去重策略
- **是否有任何场景会带商户名**——唯一一笔样本（扫商户码付款）不含，但样本只有一笔
- **真实微信通知走完整链路并出现在账单页**：链路的每一段都单独验证过，但整条从未在真机上跑通（模拟器产生不了 `com.tencent.mm` 的通知）
- **分类建议由真实通知触发的那条路径**：建议是在 `save()` 里算的，而模拟器造不出微信通知，所以真机上从未被真实支付触发过；分类逻辑本身有单元测试，落库映射也有，但「真实通知 → 建议」这一步没有
- 带前导零的小额金额的**真实**写法：解析器按 `\d+\.\d{2}` 处理且有单元测试，但没有真实样本背书
- 通知更新 / 重复投递的实际行为（微信是否会重复发、更新原通知、同一笔交易产生多条）
- 不同厂商 ROM（MIUI / EMUI / ColorOS 等）对通知使用权的限制与后台存活策略差异
- 微信在特殊支付场景下的通知差异（付款码 / 小程序 / 转账 / 收款 / 退款 / 零钱提现）
- 长时间运行下监听服务的存活情况（系统是否回收）

---

## 7. 尚未完成与已知边界

- 真实微信支付→解析→落库→账单→分类的最终 APK 端到端验收。朋友旧采集版对应的 Room v1 → 当前 v4 数据库升级链已经实测通过，不再是这轮真机验收的阻塞项。
- 完整去重策略：目前仍仅对字段相同的通知指纹去重；通知更新、聚合语义、同金额连续付款需真机样本。删除账单为物理删除，后续相同通知重投可能再次入账。
- ~~保活能力几乎为零~~（2026-10-03 更新）：已加**有界**的 `requestRebind`（系统明确断开、以及「打开应用时曾经连上过却还没连上」两种情况，
  一个时间窗内最多 3 次、退避递增、计数持久化）。**仍然没有**后台巡检与看门狗——那两条被刻意排除：
  它们费电、会被 ROM 限制，而且「多久没通知算掉线」本身就不成立。
  覆盖安装后的重授权提示也还没有。
- 手动记账、搜索、统计增强、Unknown 闭环、可解释分类、隐私中心均未开始；`DedupEngine` 尚未抽出。
- `LogPolicy` 是约定而非强制：Kotlin 拦不住后来的人直接写 `Log.d`。当前 logcat 已审计无 PII。
- **待确认项当前不会被自动产生**：唯一的 `WeChatParser` 只产出 `Success` 与 `Unknown`，
  没有输出 `NeedsReview` 的规则（例如金额截断检测），所以真机上暂时看不到待确认项。
- 统计还把所有行当支出累加，所以非支出的自动交易会被仓库拒绝（`SaveOutcome.UNSUPPORTED_TYPE`）。
- 更多支付场景、厂商 ROM 与长期后台存活测试；不猜未知通知格式。
- 首页仍以调试计数为主，后续可改为支出与最近账单。
- 横屏、大字体和更多设备布局尚未验证。

规则管理、月统计、账单金额/商户编辑和删除已经完成，见第 18–20 节。

---

## 8. 当前最重要的下一步

**两笔个人扫码付款（12.00 / 0.10）漏记这一轮的代码缺陷已经修掉并验证（见第 38 节），
但真机上还差一次「通知到底有没有到达应用」的确认。**

2026-10-02 的两份导出日志给出了一个**没有解释**的事实：2026-10-01 20:01 之后直到 10-02 23:26，
日志里**没有任何一条来源通知回调**，而期间用户在用微信付款、无障碍服务也确实在跑（同日有 4 条
页面转储）。这意味着 10-02 那两笔很可能是**通知根本没有送到应用**，而不是解析漏了。
0.6.4 起这件事不再靠猜：文件头的「采集状态」会直接写出
「最近一次来源通知回调是什么时候」「本进程监听连接是否观测到」「最近一次重新绑定」。
**没有回调不等于断开**——这一点在文案里也写明了。

真机验收的最小动作（见第 38 节末尾）：装 0.6.4 → 打开一次应用 → 做一笔真实付款 →
在微信「微信支付」会话里打开那笔的交易详情页 → 导出日志。三种结果对应三条路：

1. **有通知回调 + 有已入账** → 漏记已修好；
2. **有通知回调 + 没有入账** → 看识别结果列与原因码，是解析问题，按原因码修；
3. **没有任何来源通知回调、且「最近一次重新绑定」也跟着增长** → 问题在设备端投递，
   要继续查 ROM 的后台策略，而不是继续改解析器。

**开发侧**：按 `docs/development/CLAUDE_DEV_HANDOFF.md` 的 P0/P1/P2 顺序推进，
**真机验收完成前不做大规模重构**（研究报告第 25.1 节铁律）。

---
## 9. 为什么必须拿到真实通知日志才能继续开发 Parser

> **2026-09-22 更新：这个约束已经满足，第一个真实样本已到手（见第 4 节）。**
> 回头看，坚持这条约束是对的。真实通知的格式和当初每一种合理猜测都不一样：金额不在 `bigText` 而在 `text`；文本带一个长度可变的 `[N条]` 前缀；`template` 为空，不是 BigTextStyle；`extras` 里没有任何微信自定义键；**而且完全没有商户名**。如果当初靠猜写了 Regex，这些代码现在要全部重写，还会把错误假设带进分类设计。下面这段保留原文，作为后续再遇到「格式未知」时的判断依据。

这是本项目的硬约束，不是流程上的拖延。

**微信支付通知的格式是未知量，不是可以合理默认的东西。** 具体风险：

1. **字段位置不可猜。** 金额可能在 `text`、可能在 `bigText`、可能在 `textLines`、也可能只在 `extras` 的某个微信自定义键里。猜错一个字段，整个 Parser 就是空的。

2. **格式可能因场景而异。** 扫码付、付款码、小程序支付、转账、退款，微信完全可能使用不同的通知模板。基于单一假设写出的 Regex，可能只对其中一种生效。

3. **错误假设的代价是全部重写。** 提前写几百行 Regex 和解析规则，一旦真机样本证明格式不符，这些代码不是"需要调整"，而是**全部作废**。而且更糟的是：一个看似能跑但实际解析错的 Parser，会静默产生错误账单，比没有功能更难排查。

4. **没有样本就无法写测试。** Parser 是本项目最需要单元测试的部分（金额解析、边界情况）。测试用例只能来自真实样本。

**因此：在拿到真实通知原文之前，零解析代码是正确的状态，不是未完成的状态。**

---

## 10. 后续开发计划与优先级

### 阶段二：交易识别（2026-09-22 已完成）

- ✅ `PaymentNotificationParser`（`notification/PaymentNotificationParser.kt`）
  - 输入 `NotificationData`，输出 `TransactionCandidate?`；识别不了的格式返回 null，绝不猜
  - 已识别格式：`title = 微信支付`、`text = [N条]微信支付: 已支付¥X.XX`，`[N条]` 前缀按可选处理
  - **金额用 `BigDecimal`**，禁止 `Float`/`Double`
  - 12 个单元测试，覆盖真机样本、无前缀、前导零、四位数金额、全角冒号、退款、聊天里冒充的「已支付¥」、text 为空等
- ✅ `TransactionCandidate`（`data/model/TransactionCandidate.kt`）
  - 字段：amount / merchant / occurredAt / rawNotificationText / confidence
  - **没有 `paymentMethod` 和 `id`**：来源（微信）由包名允许列表推导，`id` 是持久化层的事——现在加进去就是永不变化的死字段
- ✅ `TransactionEntity` + `TransactionDao` + `TransactionRepository`
- ✅ `AppDatabase` 版本 1 → 2，含 `MIGRATION_1_2`
- ✅ 接进 `WeChatNotificationListenerService`
- ⬜ 其他支付场景的解析规则（需要新样本，见第 8 节）

### 阶段三：防止重复记账（部分实现）

背景：微信可能重复通知、更新原通知、同一笔交易产生多条通知。

**已实现**：`fingerprint`（包名 + notification key + postTime + 金额 + 原文的 SHA-256）上的唯一索引，配合 `OnConflictStrategy.IGNORE`，抑制**字段完全相同**的重复投递。

**未实现**：时间窗口、跨通知合并等规则。原计划是「综合 notification key + notification id + 金额 + 商户 + 时间窗口」，但其中 `[N条]` 语义与 `notificationId` 是否恒定都还没确认，所以先只做保守版本。

注意「更新原通知」应当**正确**地记成两条：金额和时间都变了，就是两笔。只有所有字段完全一致的重投才该被忽略。

### 阶段四：自动分类（2026-09-22 已完成，原设计已改）

原设计是「按商户关键词建规则，优先级：用户自定义规则 > 历史商户规则 > 内置关键词 > 其他」。通知里没有商户名（第 4 节已确认），所以：

- 规则的键从「商户关键词」换成 **金额 + 时段**（`TimeBucket`，四段）
- 优先级顺序保持不变：用户教过的规则 > 内置启发式 > 不给建议
- 增加了**「推测 / 已确认」两态**——这是原设计没有的，也是本次最关键的补充：没有商户名，分类只能是推断，推断必须和事实分得开

已实现：`TransactionClassifier`、`category_rules` 表、`transactions.category` 与 `userConfirmed` 字段、账单页分类芯片与选择器、待处理筛选、从用户修正中学习。

已补齐：规则管理（查看 / 删除），见第 18 节。

### 阶段五：账单与统计 UI（账单页只读部分 2026-09-22 已完成）

- ✅ 账单页（只读）：按日期分组显示交易、本月 / 今日汇总、展开看通知原文
- ✅ 账单页编辑：修改金额 / 修改商户 / 修改分类 / 删除（第 20 节）
- ✅ 统计页：按月总支出、已确认分类金额与占比、待确认和未分类（第 19 节）
- ⬜ 首页补齐：本月支出、今日支出、最近交易——当前首页显示的是**调试计数**（今日捕获通知数 / 疑似支付数），不是支出

编辑与分类都依赖第 4 节那个「没有商户名」的产品决策，方向定了再动。

### 明确不在第一版范围内（但代码结构需为其预留）

支付宝通知自动记账、银行卡支付通知、退款识别、收入识别、转账识别、信用卡还款、账单导入、CSV/Excel 导出、预算管理、周期性支出、AI 自动分类、自然语言查询账单、云端同步、多设备同步。

---

## 11. 架构决策、已解决的问题与踩过的坑

### 架构决策

| 决策 | 理由 |
|---|---|
| **通知监听服务只做接收/转换/转交** | Service 不承担任何业务规则。后续接入解析时只加一行 `parser.parse(data)` → `transactionRepository.save(...)`，Service 本身不动 |
| **`NotificationData` 与 Android API 解耦** | 让 Parser 可以脱离 Android 框架做单元测试 |
| **允许列表用 `Set<String> PAYMENT_SOURCE_PACKAGES`** | 规格要求"正式模式只处理允许列表中的支付来源"。扩展支付宝时只需追加一行，不改判断逻辑 |
| **不使用 Hilt** | 第一版只有两个 Repository，手动依赖容器（`AutoLedgerApp`）足够；Hilt 会增加编译时间和理解成本 |
| **默认只记录命中支付关键词的通知**（2026-09-22 由默认全量改为默认关闭） | 原决策是默认全量记录，理由是"任何关键词预过滤都可能把目标通知滤掉"——但那条理由只在**本机自测**时成立，代价是"自己的聊天进日志"。改为由他人设备代测后，同样的默认值等于索取对方的聊天记录，不可接受。开关保留，供采集失败时做诊断，用来区分"权限没生效"和"关键词没命中"。这条改动引入了新风险：见第 6 节 |
| **子页面不用 `TopAppBar`，自研 `ScreenHeader`** | 子页面嵌在根 `Scaffold` 已内缩的内容区里，`TopAppBar` 会再次应用系统栏 insets，导致顶部双倍留白 |
| **`Bundle.get` 虽被标记废弃仍保留** | API 33 起推荐类型化 getter，但这里要遍历**未知**的 extras，无法预知类型；逐个类型试探反而更容易漏字段。已用 `@Suppress("DEPRECATION")` 加注释说明 |
| **`android:allowBackup="false"`** | 本应用存储通知内容，不允许被系统备份带走 |
| **`BIND_NOTIFICATION_LISTENER_SERVICE` 服务用 `exported="false"`** | 系统通过该权限绑定服务，`exported="false"` 不影响；这是官方文档的写法 |
| **分类建议只在交易写入时算一次，不回溯历史**（2026-09-22） | 若每次读列表都重新算，用户新教一条规则会让历史账目集体改分类。那不是学习，是篡改 |
| **分类分「推测」和「已确认」两态**（2026-09-22） | 通知里没有商户名，分类只能是推断。推断若和用户确认的混在一起显示，错的分类会静默污染统计，用户也不知道哪几笔是猜的 |
| **规则命中仍是推测，只有逐笔确认才算已确认**（第 18 节修订） | 同金额、同时段可能是不同用途。用户明确勾选后才学习，旧版来源不明的数据待复核 |
| **清除分类不写规则**（2026-09-22） | 撤销不是一条「以后都这样」的指引 |
| **内置启发式宁可漏给建议也不猜**（2026-09-22） | 错的分类既污染统计，又容易被顺手确认成一条长期生效的错误规则。只放 2–3 元→交通、中午≤100 元→餐饮 这两条高置信度规则 |

### 已解决的环境问题

**这台机器原本没有任何 Android 开发环境**（无 JDK、无 Android Studio、无 SDK、无 Gradle）。2026-09-10 从零搭建：

- JDK 17 (Temurin)：`C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot`（已写入用户级 `JAVA_HOME`）
- Android SDK：`C:\Android\Sdk`（已写入用户级 `ANDROID_HOME`）
  - 已装：platform-tools 37.0.1、platforms;android-34、build-tools;34.0.0、emulator、system-images;android-34;google_apis;x86_64
- Gradle 8.9：`C:\Gradle\gradle-8.9`（仅用于首次生成 wrapper，日常用项目内 `gradlew.bat`）
- 模拟器 AVD：`autoledger_test`（Pixel 6 / Android 14 / x86_64），WHPX 加速可用，**保留备用**

### 踩过的坑（避免重复处理）

1. **`sdkmanager --licenses` 的许可提示吃不到管道输入。**
   `echo y | sdkmanager` 在 cmd 和 PowerShell 下都无效——bat 内部会再起一个 java 进程，stdin 传不进去。报错表现为 "Skipping following packages as the license is not accepted"。
   **可行做法**：直接写许可文件 `C:\Android\Sdk\licenses\android-sdk-license`，内容为回车分隔的哈希：
   `24333f8a63b6825ea9c5514f83c2829b004d1fee`（android-sdk-license）、
   `84831b9409646a918e30573bab4c9c91346d8abd`（android-sdk-preview-license）。

2. **`Get-ChildItem` 对目录项取 `.Length` 得到 `null`，显示为 0 MB。**
   曾据此误判 sdkmanager 下载卡死，实际文件正在正常增长（已下到 827 MB）。
   **判断下载进度要用** `Get-Item <具体文件路径> | Select Length`，不要用 `Get-ChildItem` 的目录汇总。

3. **写入源码时混入过一个不可见控制字符 U+0001。**
   出现在 `DebugLogRepository.fingerprintOf()` 的 `joinToString` 分隔符里，肉眼完全看不出来，定位靠逐字符 dump。
   **预防**：新增/修改文件后可用脚本扫描 `char < 0x20` 且非 `\t\n\r` 的字符。同类问题：注意文件不要带 UTF-8 BOM（当前项目所有文件均为无 BOM）。

4. **模拟器启动时报 `Unable to connect to adb daemon on port: 5037`。**
   原因是 emulator 启动时 adb server 尚未运行，模拟器无法注册。
   **解决**：先 `adb start-server`，模拟器随后会出现为 `offline`，boot 完成后变为 `device`。

5. **模拟器上无法验证真实微信通知。**
   `cmd notification post` 发出的通知来源包名固定是 `com.android.shell`，且该命令不支持覆盖包名。
   **曾用的验证方法**：临时把 `com.android.shell` 加入允许列表 → 验证全链路 → 回滚 → 用最终 APK 复测确认回滚生效（确认非允许列表来源被丢弃）。
   这个坑在后续开发 Parser 时会再次遇到，届时需要同样的临时手段，或考虑构建一个测试用 APK。

### 待真机确认的潜在问题

- 各厂商 ROM 的后台限制可能导致 `NotificationListenerService` 被系统回收
- 微信可能对通知做混淆或延迟投递
- 部分 ROM 可能不在 `enabled_notification_listeners` 中按标准格式写入（`NotificationAccess.isGranted()` 目前只比较包名以增强兼容性，但未经多 ROM 验证）

---

## 12. 2026-09-22 变更：采集版 APK

起因：开发方没有 Android 设备，改为由朋友在自己手机上代测。而当时的默认配置会把对方微信的**全部**通知（含聊天消息预览）写进本机日志——等于让人帮忙测个 App 就得交出聊天记录，不能就这么把 APK 发出去。

两处改动：

1. `settings/AppSettingsRepository.kt` —— `logAllWeChatNotifications` 默认值由 `true` 改为 `false`（数据类默认值和 DataStore 读取的兜底值两处都改了）。只改默认值，开关本身保留，采集失败时要做诊断需要它。
2. `notification/PaymentHint.kt` —— `KEYWORDS` 追加 `"支付"`、`"付款"`，当前共 13 个词。这个列表的语义变了：原本只用于高亮（漏词没有损失），现在同时是记录闸门（漏词等于丢样本），而远程重测要再麻烦对方一次，所以补进这两个高精度短词。

影响范围：新装 APK 默认只记录命中关键词的微信通知；已装旧版若用户从未手动切换过该开关，升级后也会跟随新默认值。

产物：`app-debug.apk`，10.43 MB，SHA256 `1290571D81FDB4B888294B7C84EC76F10E91959A6CC9C03EE14A8769D26272D3`。（该产物已被第 15 节的构建取代，当前产物见第 5 节。）

构建：`assembleDebug` 通过，零 error。

版本控制：2026-09-22 已 `git init`（分支 `main`），首次提交 `70a0e6f`。作者身份是**仓库级**配置 `xiaow9174-cmyk <296091890+xiaow9174-cmyk@users.noreply.github.com>`（GitHub noreply 地址，将来推到 GitHub 会挂到账号下且不暴露真实邮箱）。无远程仓库。

同时修了 `.gitignore`：原来的 `/build` 是根目录锚定写法，**漏掉 `app/build/`**（870 个中间产物加 APK），已改为 `build/`，并补上 `.kotlin/` 和 `.claude/settings.local.json`。首次提交 46 个文件，零构建产物。

---

## 13. 2026-09-22：第一个真实样本到手

朋友真机代测成功，捕获到第一笔真实微信支付通知。样本原文存于 `samples/2026-09-22-wechat-pay-9.00.txt`，**已纳入版本控制**——样本是 Parser 单元测试的唯一来源，不能让它只存在于聊天记录里。

这一步打开了阶段一的闸口：真实 `com.tencent.mm` 通知确实能被捕获，金额位置和文本格式已经明确（见第 4 节）。

同时暴露两个此前完全没有预料到的问题：

1. **通知里没有商户名** —— 冲击第 1 节的核心功能和第 10 节阶段四的分类设计。这是产品级决策，不是实现细节
2. **`[N条]` 前缀的语义未知** —— 如果它代表多笔交易被聚合进同一条通知，那么「不漏账」的前提就不成立，架构要改

因此下一步不是直接写 Parser，而是先做第 8 节那轮**针对性补样本**：连续两笔支付（验证 `[N条]` 语义与 `notificationId` 是否恒定）、带前导零的小额金额、以及扫码付给真实商户（确认商户名是否有可能出现）。

本次同步更新了第 4、6、8、9、10 节。

---

## 14. 2026-09-22：PaymentNotificationParser 实现

样本到手当天就写了解析器，直接用真机样本当测试夹具。

新增文件：

- `app/src/main/java/com/autoledger/data/model/TransactionCandidate.kt`
- `app/src/main/java/com/autoledger/notification/PaymentNotificationParser.kt`
- `app/src/test/java/com/autoledger/notification/PaymentNotificationParserTest.kt`

构建改动：`gradle/libs.versions.toml` 与 `app/build.gradle.kts` 加入 JUnit 4.13.2（`testImplementation`）。项目此前没有任何测试依赖，也没有 test 源集。

几个关键判断：

- **只识别已确认的那一种格式，识别不了就返回 null。** 宁可少记一笔，也不要写出一笔金额错误的账——一个能跑但解析错的解析器比没有解析器更难排查
- **金额正则故意不支持千分位逗号。** 样本里没出现过；与其猜一种写法，不如让不认识的格式直接落空，这样失败是可发现的
- **`[N条]` 前缀按可选处理。** 它的语义（未读数还是交易聚合）尚未确认，但两种解释下都必须容忍这个前缀
- **`merchant` 恒为 null**，因为通知里就没有这个信息，不是解析遗漏
- **`TransactionCandidate` 不含 `paymentMethod` 和 `id`**：来源由包名允许列表推导，`id` 属于持久化层。字段列表以本文档第 10 节为准，那里已按实现更新

验证：`testDebugUnitTest` 通过，12 个用例，0 失败 0 跳过。

解析器写完后**当时没有重建 APK**（它还没接进监听服务，重建只会让第 5 节的 SHA256 白改一次）。紧接着完成落库与接线后就重建了，见下一节。

---

## 15. 2026-09-22：交易落库与接线

解析器之后紧接着把落库链路打通，同一天完成。

新增文件：

- `data/local/TransactionEntity.kt`
- `data/local/TransactionDao.kt`
- `data/local/BigDecimalConverter.kt`
- `data/repository/TransactionRepository.kt`
- `util/Fingerprint.kt`
- `app/src/test/java/com/autoledger/data/repository/TransactionRepositoryTest.kt`

改动文件：

- `data/local/AppDatabase.kt` —— 版本 1 → 2，新增 `transactions` 表与 `MIGRATION_1_2`，加 `@TypeConverters`
- `AutoLedgerApp.kt` —— 手动依赖容器里加上 `transactionRepository`
- `notification/WeChatNotificationListenerService.kt` —— 接上解析与落库
- `data/repository/DebugLogRepository.kt` —— 改用公共的 `Fingerprint`

几个关键判断：

- **金额以字符串落库**（`BigDecimalConverter`）。不用 SQLite 的 REAL——那是浮点，金额过一遍浮点就会出现 0.1 + 0.2 那一类误差
- **记账不受「调试模式」开关影响。** 原代码用 `debugModeEnabled` 挡住了整个处理流程，那等于关掉调试就关掉记账。现在记账只由「自动记账开关」和「微信支付监听」控制，调试模式只管日志
- **指纹实现抽成了 `util/Fingerprint`。** 原本 `DebugLogRepository` 里有一份私有实现，落库要再用一次。这个函数在本项目历史上混进过一个不可见控制字符（第 11 节踩坑记录第 3 条），留两份拷贝等于留两份隐患
- **去重只做保守版本**：指纹包含 postTime 与通知原文，所以「微信更新原通知」这种金额和时间都变的情况会被正确记成两笔，只有字段全同的重投才被忽略。更复杂的时间窗口规则等 `[N条]` 语义确认后再做

验证：

- `testDebugUnitTest` + `assembleDebug` 通过；15 个单元测试（解析器 12 + 仓库 3），0 失败 0 跳过
- **Room 1→2 迁移在模拟器上实测通过**：先装 v1 APK 建库（确认 `PRAGMA user_version` = 1、只有 `debug_notification` 表），再覆盖安装 v2。启动后进程存活、`user_version` = 2、`transactions` 表与两个索引都在，logcat 无 `IllegalStateException`。Room 的身份哈希校验通过，说明迁移产出的 schema 与 `TransactionEntity` 的预期一致——这是这段 DDL 唯一可靠的验证方式
- 仓库层用假 DAO 做 JVM 单元测试，覆盖字段映射、重复投递被忽略、以及**同一通知槽位的两笔不同支付各记一笔**
- **未覆盖的**：真实微信通知走完整链路并成功落库，没有实测过——模拟器产生不了 `com.tencent.mm` 的通知，这一环要等下一次真机测试

---

## 16. 2026-09-22：账单页

阶段五的第一块：把已落库的交易显示出来。在此之前交易虽然在写库，但界面上完全看不到，没法用肉眼判断记账对不对。

新增文件：

- `ui/bills/BillsSummary.kt`、`ui/bills/BillsViewModel.kt`（`BillsScreen.kt` 是重写）
- `util/MoneyFormat.kt`
- `app/src/test/java/com/autoledger/ui/bills/BillsSummaryTest.kt`
- `app/src/test/java/com/autoledger/util/MoneyFormatTest.kt`

改动文件：

- `data/local/TransactionDao.kt`、`data/repository/TransactionRepository.kt` —— 新增 `observeAll()`
- `util/TimeFormat.kt` —— 新增 `startOfMonth()` / `dateOf()` / `clock()`
- `ui/common/Components.kt` —— 原本 `HomeScreen` 里的私有 `StatCard` 提升为公共 `StatTile`，两个页面共用
- `ui/home/HomeScreen.kt` —— 改用 `StatTile`，并修掉已经过期的文案（副标题和「当前阶段」卡片还写着「拿到真实通知样本之后再做什么」，而样本早已到手、解析器也早已实现）

几个关键判断：

- **汇总在 Kotlin 里用 `BigDecimal` 累加，不用 SQL 的 `SUM`。** 金额是以字符串落库的，SQLite 的 `SUM` 对它无效，强行转型会引入浮点误差。代价是要把行读进内存——个人记账的量级无所谓
- **账单页只读。** 编辑与分类都依赖「没有商户名」那个产品决策（第 4 节），方向没定就先做很可能白做
- **商户名位置如实显示「通知未提供商户名」**，不假装有数据。这样产品限制在界面上是可见的，不会被后来的人当成 bug

验证：

- 20 个单元测试全绿（解析器 12 + 仓库 3 + 汇总 3 + 金额格式 2）
- 模拟器实测：往 `transactions` 表直接插入 4 笔跨日期、跨月的交易后，账单页显示本月支出 ¥45.51、今日支出 ¥9.01，按日分组为 2026-09-22（¥9.01）/ 09-20（¥36.50）/ 08-13（¥100.00），当天合计与跨月排除都正确；展开明细能看到通知原文、来源包名、指纹，`¥` 与 `[1条]` 前缀显示完整
- 首页在 `StatTile` 重构后渲染正常
- **未覆盖的**：交易从真实微信通知一路走到账单页的完整链路——模拟器产生不了 `com.tencent.mm` 的通知

---

## 17. 2026-09-22：分类建议与从修正中学习

产品方向的一次明确决策。起因是第 4 节的发现——微信支付通知里没有商户名，第 1 节写的「根据商户名称自动归类」前提不成立。

讨论过的三个方向：只记金额和时间不做分类 / 分类全手动 / 用金额 + 时段 + 重复模式自动推断。选了第三个，因为**它是前两个的超集**——不确认就一直躺在推测态（等于手动），从不理它也等于不分类；反过来先做前两个，以后想要自动建议就要动数据库、改账单页、重做统计。

新增文件：

- `data/model/Category.kt`、`data/model/TimeBucket.kt`
- `data/local/CategoryRuleEntity.kt`、`CategoryRuleDao.kt`、`CategoryConverters.kt`
- `classify/TransactionClassifier.kt`
- `app/src/test/java/com/autoledger/classify/TransactionClassifierTest.kt`

改动文件：

- `data/local/TransactionEntity.kt` —— 加 `category`（可空）与 `userConfirmed`（`@ColumnInfo(defaultValue = "0")`）
- `data/local/TransactionDao.kt` —— 加 `findById` / `updateCategory`
- `data/local/AppDatabase.kt` —— 版本 2 → 3，新增 `MIGRATION_2_3`
- `data/repository/TransactionRepository.kt` —— 写入时算建议；改分类或确认时写规则
- `ui/bills/BillsViewModel.kt`、`ui/bills/BillsScreen.kt` —— 分类芯片、选择器、待处理筛选
- `AutoLedgerApp.kt` —— 依赖容器加上 `categoryRuleDao`
- 第 1 节重写了核心功能描述

几个关键判断：

- **建议只在交易写入时算一次，不回溯历史。** 否则用户新教一条规则，历史账目会集体改分类
- **规则命中算已确认，只有内置启发式才算推测。** 规则是用户自己教的模式，天天要求重确认等于学习没生效
- **内置启发式只放两条高置信度规则。** 宁可漏给建议落到「未分类」，也不给大概率错的分类——错的分类既污染统计，又容易被顺手确认成一条长期生效的错误规则
- **清除分类不写规则。** 撤销不是一条「以后都这样」的指引
- **规则的键是精确金额 + 时段，不是金额区间。** 区间能泛化但会引出规则冲突与优先级问题；精确匹配可预测。代价是同一家店涨了五毛就学不到，这个限制先接受
- **没有做规则的管理界面。** 这是已知缺口：规则只能写、不能看也不能删，误确认一次就长期生效（第 7 节）

验证：

- 33 个单元测试全绿（解析器 12 + 仓库 9 + 分类器 7 + 汇总 3 + 金额格式 2）
- **Room 2 → 3 迁移实测通过**：用 `git worktree` 从旧 commit 构建出 v2 APK（不动工作区），装 v2 建库再覆盖装 v3，`user_version` 变 3、`category_rules` 表与三个索引齐全、无崩溃。这次最需要验的是 `userConfirmed` 的 `DEFAULT 0`——Room 会把实际默认值与预期默认值逐列比对，漏写就崩
- **分类界面与学习闭环实测**：插入覆盖三种状态的数据后确认，未分类（错误色）/ 推测（次要色 + 「推测」字样）/ 已确认三种渲染区分正确；「待处理 3」计数正确；点芯片选「购物」后该笔变为已确认、计数降到 2，且数据库里出现了 `(9.00, EVENING) → SHOPPING` 规则；切到「待处理」筛选只显示 2 笔，而汇总仍是全部交易的 ¥70.00 / ¥31.00
- **未覆盖的**：分类建议由真实微信通知触发的那条路径。建议在 `save()` 里算，而模拟器造不出 `com.tencent.mm` 的通知，所以真机上从未被真实支付触发过

---

## 18. 2026-09-22：分类规则管理与学习控制

按用户确认的顺序开始：规则管理 → 统计 → 账单编辑 → 真机验收准备。

- 设置新增分类规则管理页，查看精确金额、时段、分类并删除；删除不回写历史账单。
- 修改分类默认只作用于当前账单，明确勾选后才创建或替换同条件规则；一键确认不自动学习。
- 规则命中仍是推测，必须与逐笔确认区分；新增 categoryOrigin（USER / RULE / HEURISTIC / NONE / LEGACY）。
- Room 升至 v4。旧数据保留分类及原标记，但来源统一 LEGACY，界面作为旧版待复核；这是因为 v3 无法区分规则自动确认与人工确认。
- 33 个 JVM 测试通过；从隔离 worktree 构建 v3，模拟器装旧版并写入一笔 9.00 FOOD 与一条规则，覆盖安装 v4 后 user_version=4、原数据保留、categoryOrigin=LEGACY、5 个业务索引齐全，进程存活且 AndroidRuntime 无异常。
- 本阶段 APK SHA256：3C9C4699A2265FA767A8D2CB629C877F1B74A435422054221305B3C312120034。后续功能仍在开发，最终 APK 以第 5 节为准。
- 真机微信端到端仍未验证。第 3、11、17 节中“规则命中算已确认”为旧版行为，现由本节覆盖。


---

## 19. 2026-09-22：月统计

新增 StatsSummary / StatsViewModel，统计页支持切换月份及回到本月。月份区间使用本地时区的月初（包含）至下月月初（不含）。金额与占比均用 BigDecimal 计算。

已确认分类只纳入 USER 且 userConfirmed=true 的记录；RULE、HEURISTIC、LEGACY 计入待确认，空分类计入未分类。各项占比以全部月支出为分母，空月不除零。

验证：3 个统计测试覆盖来源隔离、跨月边界、0.10+0.20 和空月；模拟器 50.00 分为已确认 10.00 / 待确认 34.00 / 未分类 6.00，比例 20% / 68% / 12%。切到上月只显示 100.00，已检查实际截图。

---

## 20. 2026-09-22：账单编辑、删除与数据一致性

账单展开后可编辑金额、补录商户和删除。金额仅接受正数及最多两位小数；输入后统一为两位，原始通知及去重指纹保持不变。金额变化时清除未经逐笔确认的推测，已确认分类保留；既有规则不随编辑或删账自动修改。

分类确认与可选学习、金额更新与清除推测使用 Room 事务。数据库写入异常会显示在账单/规则页。规则匹配按 BigDecimal 数值比较，学习使用两位金额文本。

顺带修正“清空所有本地数据”旧实现只清日志和设置的问题：现在清空账单、规则、日志并重置设置；提示同步说明范围。首页/设置过期阶段文案已更新，版本提升到 0.2.0。

最终验证：41 个 JVM 测试通过，assembleDebug 成功。模拟器将 6.00 改为 0.10 和 TestShop，月汇总从 50.00 变为 44.10；删除后为 44.00，统计同步。勾选学习后出现规则，删除规则后原账单分类保留。清空后三个业务表计数均为 0，Room 仍为 v4。验证记录与截图位于 docs/verification/。

APK 路径及最终哈希见第 5 节。尚未验证项仍见第 6、7 节，不把模拟器注入数据当作真实通知测试。

---

## 21. 2026-09-22：真机验收准备

已新增 docs/真机验收.md，包含最终 APK 路径和哈希、安装与通知授权步骤、两笔不同金额商户付款、分类学习/删除、账单编辑和统计核对，以及结果回传表。

真机验收尚未执行：用户没有 Android 设备，等待朋友方便时测试；没有代发消息或安装到他人设备。下一阶段根据真实日志处理漏记/重复及新格式，保留 samples/ 原文。

---

## 22. 2026-09-22：真机验收前的 v1→v4 完整迁移验证

真机验收前先建立回退点提交 `b4e6fe3`，把 0.2.0 功能、测试、验证截图和文档完整固化。提交前 `git status` 未出现 `app/build/`。

随后用 `git worktree` 从初始提交 `70a0e6f` 构建 v1 APK，不改主工作区。v1 安装并首次启动后 `PRAGMA user_version = 1`；再用当前 0.2.0 APK `adb install -r` 覆盖，启动后 `user_version = 4`。数据库存在 `debug_notification`、`transactions`、`category_rules` 三张表，以及 `index_transactions_fingerprint`、`index_transactions_occurredAt`、`index_category_rules_amountText_timeBucket` 三个指定索引。进程 PID 6678 存活；升级前清空 logcat，升级启动后 `AndroidRuntime` 错误输出为空，未观察到 `IllegalStateException`。

主工作区 0.2.0 APK 在 worktree 构建前后 SHA256 均为 `73C5DC4AFBB3177FFF5E27EF8D12E5FDC0D14722061D06BF1FF495DE12620843`，说明 v1 构建没有覆盖当前产物。验证后已从模拟器卸载 AutoLedger，并移除临时 worktree。
---

## 23. 2026-09-23：OPPO 真机未记账调查与 0.2.1 诊断版

用户反馈：OPPO Reno 10、普通微信、Android 版本未知；自动记账/微信监听/调试均开启，付款时系统通知栏有支付通知，转账和扫码均未新增账单。导出仅有 17:04:18 的连接事件，样本存于 samples/2026-09-23-real-device-listener-only.txt。该事件不含微信通知，不能据此认定解析错误或系统没有投递。

对比旧采集版 70a0e6f：Manifest、通知提取、关键词与设置没有变化；新增记账路径排在原文日志之前，若保存/分类失败，会把通知日志一起跳过，只留下 logcat。这是已确认的诊断缺陷，但尚无证据证明是本次真机根因。

改动：新增可测试的 NotificationProcessor，原文与记账各自保护；调试模式记录开关跳过、提取失败、未命中关键词（不保存聊天正文）、格式不支持、保存异常类型、成功、重复。连接事件带开关状态，断开事件可记录。首页不再将系统事件计入微信原文条数，也不再把授权状态直接宣称为正在接收。日志导出带版本和当前开关。来源允许列表不变，没有扩充未知通知解析格式。转账仍不在已验证支持范围。

版本 0.2.1 / versionCode 3，数据库仍 v4，本轮不涉及迁移。51 个 JVM 测试通过；独立测试 APK 在模拟器以已知样本文本走 NotificationExtractor→解析器→实际 Room，验证入账、重复抑制、异常保留原文与系统事件不计入微信日志。只验证内部链路，不代表真实微信或 OPPO 投递已通过。详细证据见 docs/verification/2026-09-23/验证记录.md。

下一步：覆盖诊断版，在通知使用权中关闭再打开 AutoLedger，退出微信到桌面，收到一条内容为“诊断测试”的普通微信系统通知；不需要付款，不需要打开全量正文采集。若有无关键词接收事件，说明普通微信回调可达，再以支付日志分辨格式与保存问题；若仍只有连接，且通知栏确有新微信通知，则继续检查设备端通知投递。此次没有验证真机问题已解决。

---

## 24. 2026-09-23：0.3.0 通知取证版（Room v4 → v5）

起因：OPPO 真机那次只留下一条「监听已连接」事件，事后无法判断是系统没投递、还是投递了但被应用
自己弄丢，也拿不到 `[N条]` 的任何结构证据。竞品研究（`docs/research/`）确认 **`[N条]` 的语义
连 SmartLedger 和 Seamless 都没解决**，只能靠自己的真实样本回答。所以本阶段的目标不是加功能，
而是**让下一次真机一定能看见足够证据**。

**采集字段扩展**：`NotificationData` 新增 `flags` / `group` / `groupKey` / `channelId` /
`summaryText` / `infoText`，派生 `isGroupSummary`。`DebugNotificationEntity` 相应新增 9 列
（另含 `formattedText` 与 `aggregatedCount`）。字段分三类，**解析器只读业务字段**，
诊断字段不参与任何判定——采证据不能顺带改变任何一笔账的结果。

**`NotificationNormalizer`（新层）**：只做四件事——全角数字/冒号转半角、`￥`→`¥`、
空白压缩、剥 `[N条]` 前缀并把 N 记进 `aggregatedCount`。正文合并按「互含去重保留更长者」，
因为 `text` 与 `bigText` 常一个是截断版。
**刻意不做 `＄`→`¥`**：参考项目有这种映射，那会把美元金额静默变成人民币，金额错了比不识别更糟。

**`[N条]` 只记录不解释**：`aggregatedCount` 只是把文本里已有的 N 存下来，
**绝不据此推断有几笔交易**。N 是未读数还是交易聚合数仍需真实样本判定。

**隐私边界**：没命中支付关键词的通知（绝大多数是聊天消息）**不保存内容**，
诊断行只记结构（flags、是否聚合摘要、groupKey 有无、channelId）。
`groupKey` 只记有无、不记值——它内含通知 id 与 uid，不是要找的答案。

**Room schema 导出打开**：`exportSchema = false` → `true`，schema 落在
`app/schemas/com.autoledger.data.local.AppDatabase/`。这是本轮的基础设施改动：
**没有 schema 文件就没法自动测迁移**，之前每次迁移只能靠「装旧版 APK 再覆盖安装」人工验证。

**新增迁移 `MIGRATION_4_5`**：9 条 `ALTER TABLE ADD COLUMN`。`flags` 与 `isGroupSummary` 是
NOT NULL，必须带 `DEFAULT 0`（理由同 v3 的 `userConfirmed`）。老行拿到的是 `flags = 0`，
这是**推定值不是观测值**——老行本来就没记过，无法还原。

**测试与验证**：
- `testDebugUnitTest`：**71 通过 / 0 失败**（新增 `NotificationNormalizerTest` 12 个、`DebugLogExportTest` 5 个）
- `connectedDebugAndroidTest`：**6 通过 / 0 失败**（3 通知管线 + 3 迁移）
- `MigrationTest` 覆盖 4→5 数据保留、交易表不受影响、以及 **v1→v5 完整链**
- `testInstrumentationRunner` 从自定义 Instrumentation 改为标准 `AndroidJUnitRunner`，
  原来那个只能单独跑、无法与迁移测试并存
- **人工覆盖安装验证**：从 `10c8734` 用 `git worktree` 构建 v4 APK → 模拟器建库（`user_version=4`）
  → 覆盖安装 0.3.0 → `user_version=5`、9 列齐全、`AndroidRuntime` 无输出、进程存活；
  验证后已移除 worktree
- 导出文本的格式化抽成纯函数 `DebugLogExport` 并加测试：它是真机取证**唯一的回传载体**，
  缺一个字段就要再麻烦测试者跑一次，不能靠人工跑一遍看看

**v1 的 schema JSON 不存在**（当年 `exportSchema = false`），所以 `createDatabase(name, 1)`
拿不到 `1.json`。`MigrationTest.migrateFrom1To5WorksInOneRun` 改用原始 `SQLiteDatabase`
手工建 v1 库；`runMigrationsAndValidate` 只依赖目标版本 schema 做校验，不依赖源版本，
所以这条链路仍被真实覆盖。**后续新建迁移照抄这个模式。**

**仍未验证**：真实微信通知走完整链路、`flags`/`groupKey`/`channelId` 的实际取值、
`[N条]` 的 N 到底是多少——这些**只能来自真机**，也正是本阶段要采集的东西。

APK：0.3.0 / versionCode 4，SHA256 `ac0809ab4ef10655ed55b2bd465395ba98b74adfa1bc2cf032c5263926175f5b`。

---

## 25. 2026-09-23：Parser 架构模块化（0.3.0）

起因：原来的 `PaymentNotificationParser` 是一个「一个文件管一个渠道、返回 null 表示失败」的解析器。
加第二个渠道要改监听服务、改处理管线、再改一处包名列表；而返回 null 让所有失败长得一样——
格式不认识、不是支付、营销噪声、字段缺失全都变成同一个 null，既没法向用户解释，也没法积累未知样本。

**现在的链路**：

```
NotificationListenerService
        ↓
NotificationProcessor（编排：日志 / 记账 / 诊断三条链路各自保护）
        ↓
NotificationNormalizer（归一化 + 剥 [N条] 前缀，记录 N）
        ↓
ParserRegistry（按包名分派，加渠道只改两处）
        ↓
WeChatParser（下一个渠道在这里加实现）
        ↓
ParseResult（Success / NeedsReview / Ignore / Unknown）
        ↓
TransactionRepository（SaveOutcome: SAVED / DUPLICATE / UNSUPPORTED_TYPE）
        ↓
Room
```

**四个结果分支的含义**：`Success` 进正式账单流程；`NeedsReview` 应由用户判断且**不进入统计**；
`Ignore` 明确不是该记的事件；`Unknown` 是「值得研究但当前判不了」，原文保留供解析器升级。
每个分支都带 `parserId` / `parserVersion` / `reason`，界面能说清「为什么没记账」。

**刻意的边界**：
- **只有微信一个解析器。** 支付宝 / 银行的接口和注册机制已就位，但**没有实现**——没有真实样本就不写规则。
- **方向不默认。** 判不出收支就不判（`NeedsReview.transactionType` 为 null）。
  参考项目 Seamless 这里默认按支出处理，会把一笔退款记成新支出，双向错账。
- **`Unknown` 与 `Ignore` 分开。** 前者保留原文供研究，后者不保留。
- **`Ignore` 不写诊断事件**——给每条聊天消息都写一条会把 300 条的日志上限冲掉。
- **金额正则加了边界断言** `(?<![\d,])(\d+\.\d{2})(?!\d)`。
  没有它，`¥1,234.56` 会被匹配成 `234.56`——**读错金额比读不出金额糟得多**，这是本阶段测试抓到的真 bug。

**同时抓到并修掉的回归**：我一度把「调试模式关闭」写成了 `return`，等于让调试开关控制记账。
这正是第 15 节明确修过的老问题（记账不该受调试模式影响），由测试 `debugDisabledStillSavesWithoutRecordingContent` 抓回。

**测试**：80 个 JVM 测试（`WeChatParserTest` 15 + `ParserRegistryTest` 6 为新增）、
6 个 instrumentation 测试全部通过。数据库仍为 **v5**，本阶段无 schema 变化。

---

## 26. 2026-09-23：待确认账单（Room v5 → v6，0.4.0）

起因：竞品研究（`docs/research/`）里明确记了一条**不该学**的设计——SmartLedger 把待确认项放在
进程内的 `ConcurrentHashMap`（上限 20 条），进程一被杀就全丢，它自己的确认页里还留着
「确认信息已失效」的分支，说明作者知道会丢。用户还没来得及看，待确认的账就消失了，那等于漏账。

所以本阶段做的就是把这件事做对：**待确认是数据，不是临时状态。**

**为什么不复用 `transactions` 表**：「这是不是一笔交易」和「交易确定但分类没确认」是两件事。
后者在 `transactions` 里由 `userConfirmed` / `categoryOrigin` 表达；前者是这笔账**根本还不该进统计**。
混成一个 boolean 会让「待确认金额」这类统计无从计算。

**表结构**：`pending_transactions`，`fingerprint` 唯一索引（同一条通知的重复投递只留一条），
`amount` / `transactionType` / `merchant` **都可为 null**。读不出就存 null，界面如实显示「金额未读出」——
**不填猜测值**：用户看到 `¥12.00` 会以为系统读到了，而那是编的。

**同时给账单加 `transactionType`**（`TEXT NOT NULL DEFAULT 'EXPENSE'`）。加这列之前能入账的只有支出，
所以老行标为支出是当时唯一可能的值——这是**推定值，不是观测值**。

**确认流程**：用户填金额、选类型、可填商户 → 在同一事务里写入 `transactions` 并删除待确认行。
转正沿用待确认那一行的 fingerprint，避免同一条通知被记第二遍。忽略则直接删除——
「忽略过什么」的痕迹在调试日志里，不堆在这张表里。

**测试**：93 个 JVM 测试（待确认相关 13 个）、10 个 instrumentation 测试。
其中 `PendingTransactionPersistenceTest` 用**文件数据库**而不是内存库：
「关库再开库后待确认仍在」这件事内存库测不出来——关掉就什么都没了，等于没测。

**模拟器验证**：v5 → v6 真实覆盖安装通过（老账单保留、类型推定 EXPENSE、新表就位、无崩溃）；
待确认页与确认对话框截图核对，见 `docs/verification/2026-09-23-pending/`。

**尚未验证 / 已知缺口**：
- 真机上暂时不会产生待确认项——唯一的 `WeChatParser` 只产出 `Success` 与 `Unknown`，
  没有输出 `NeedsReview` 的规则（例如金额截断检测）。这条路径的逻辑有单测，但端到端未跑。
- 确认对话框暂不支持直接选分类（转正后在账单页分类）；`confirmPending` 的分类参数已实现且有用例。
- 统计仍把所有行当支出累加，所以非支出的自动交易被仓库明确拒绝而不是静默记成支出。


---

## 27. 2026-09-24：0.5.0 产品化（明细 / 月·年账单 / 手动记账 / 预算预警 / 增强识别架构）

**本轮主题：从「通知诊断工具」变成正常记账 App。** 信息架构见
`docs/development/PRODUCT_UI_PLAN.md`；过程细节见 `CLAUDE_DEV_LOG.md`。

### 信息架构（已实现）

底部导航：明细 / 账单 / [+] / 统计 / 设置。中央 + 进手动记账（非 tab）。
- **明细**：月份切换 + 月收/支/结余卡 + 本月预算进度 + 待确认 badge（count>0 才显示）+
  单行自动记账状态（异常才醒目）+ 按日分组账单（日期·星期·当日收/支）。
  行 = 分类图标 + 商户/备注 + 金额（类型着色）+ 自动/手动标识；展开可编辑/删除/改分类。
  **首页不再有 flags / groupKey / 最近捕获等调试内容**——全部在设置 → 调试与诊断（能力未删）。
- **账单（报表）**：月账单（汇总、较上月、分类占比条、支出 Top5、Canvas 按日趋势）+
  年账单（年汇总 + 12 个月列表，点月跳转）。数据走 DAO 范围查询不整表加载。
- **手动记账**：支出/收入/退款/转账；金额 String→BigDecimal；分类仅支出提供；
  日期时间选择器；商户/对象、备注。手动输入 = 用户确认事实（userConfirmed=true），
  指纹用 `manual|UUID`（两笔相同手动账不能被唯一索引吞掉）。
- **统计**：收入/支出切换、分类金额+笔数+占比、每日趋势、分类确认状态分布。

### 统计口径（v8 轮定义，测试固定）

收入 = INCOME；支出 = EXPENSE **毛支出**（不减退款）；退款单列；
结余 = 收入 − 支出 + 退款；TRANSFER 不进收支结余；**预算已花 = 当月已确认 EXPENSE**（同口径）。

### 预算与预警（v7 → v8）

新表 `budgets`（按月覆盖）/ `budget_alert_rules` / `alert_trigger_history`（ruleId+年月唯一）。
默认月预算 ¥2000（DataStore，可按月覆盖）；默认规则首次使用种入：比例 50% + 日期 ≤15 +
「富公哦，这么奢侈~」。`BudgetAlertEngine` 纯函数判定（严格大于），文案变量
{spent}{budget}{remaining}{percent}{day}{amount}。评估挂在 `TransactionRepository`
统一入口（SaveContext：LIVE/MANUAL/CONFIRMED 触发；IMPORT/RESTORE 不触发）；
同月只提醒一次（先占历史唯一索引再发事件，并发安全）；编辑/删除不撤回已发提醒。
通知走独立 channel「预算预警」，需 POST_NOTIFICATIONS（设置页请求，未授权安静跳过）。

### 微信好友转账 → NeedsReview（真机样本驱动）

2026-09-24 真机证据：转账发生时通知只有 `title=王俊 / text=[转账] 已被接收`，**无金额**
（samples/2026-09-24-wechat-transfer-no-amount.txt）。WeChatParser v2：
锚定 `^[转账]\s*已被接收` → NeedsReview（TRANSFER、金额 null、对象=标题）落待确认；
`[转账]` 前缀但状态未验证 → Unknown 保留原文；聊天中段「转账」不命中。

### 增强识别模式（**实现完成，待真机验证**）

完全可选默认关闭；无障碍配置只限 com.tencent.mm、只声明 canRetrieveWindowContent，
不点击/不读输入框/不截屏。capture 层：CapturedFinancialEvent + TextNode 抽象 +
WeChatTransferExtractor（只读找金额）+ TransferCompletionCorrelator
（TRANSFER + 金额 null + 同源 + 30 分钟窗 + 对象优先 → **只补全待确认金额，不自动入账**）。
真实微信页面 UI 树无样本——提取/合流只过了合成树单测，**任何文档不得写成「已验证」**。

### 验证状态（2026-09-24）

- **自动化**：132 个 JVM 测试 + 12 个 instrumentation 测试全部通过（含 4→5、5→6、6→7、7→8、1→8 迁移链）。
- **模拟器 smoke**（`docs/verification/2026-09-24-productization/`，8 张截图）：
  五个 tab 渲染正常、无调试信息残留、手动记一笔 ¥3.50 端到端入账
  （明细页 收入 0/支出 3.50/结余 -3.50、预算进度 3.50/2000、行标「手动」）、
  预算设置页默认规则正确种入并显示、全程无 FATAL。
- **仍未验证**：真实微信通知端到端（同第 26 节清单）；微信转账 NeedsReview 真机触发；
  增强识别真机行为；预算预警的真机系统通知（逻辑有单测）。
---

## 28. 2026-09-24：六页参考稿 UI 重构第一阶段（仅视觉）

按 `D:\autoledger ui reference\AutoLedger UI 重设计｜6个核心页面\01 明细首页.png` 做 Design System、底导航、公共卡片与明细首页。自绘底栏、渐变总览、预算进度、权限提示、筛选与日期账单行。业务层和数据模型未改；原有分类推测与用户确认区分、编辑/删除/跳转入口保留。细节与逐轮截图见 `docs/development/CODEX_DEV_LOG.md` 和 `docs/verification/ledger-*-432.png`。

Pixel 6 AVD 1080×2400 安装运行，缩小到 432×960 对照；初稿后做两轮视觉校准与一次行高微调，最终主账单卡约 y538–751，参考稿约 y538–752。`assembleDebug` 成功；进程存活且最近 AndroidRuntime:E 无输出。截图使用的六笔金额和商户是仅注入模拟器数据库的视觉样例，非真实微信通知测试。尚有动态数据排序、未授权状态胶囊、Android 系统栏与静态稿的差异；其余五页还未重构。版本仍为 0.5.0 / Room v8。下一页：记一笔。

## 29. 2026-09-24：六页参考稿 UI 重构第二阶段（代码完成，待设备校准）

完成记一笔、账单、统计、设置、预算与预警五个 Compose UI 页面，遵循 `D:\\autoledger\\docs\\ui-reference` 对应参考稿；复用第一阶段 Design System 和公共组件。修改范围为 `ui/manual/AddTransactionScreen.kt`、`ui/report/ReportScreen.kt`、`ui/stats/StatsScreen.kt`、`ui/settings/SettingsScreen.kt`、`ui/budget/BudgetScreen.kt` 及 `docs/development/CODEX_DEV_LOG.md`。未修改 ViewModel、Repository、Room/数据库、通知监听、识别/分类、预算引擎/预警条件或统计计算。统计环图用 Compose Canvas 绘制既有统计切片；报表“查看全部”只使用 UI 局部状态。

每页单独执行 `assembleDebug --offline --console=plain` 并通过，最新 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。本机没有 Android Emulator，因此本阶段没有设备安装、运行截图、Compose Preview 渲染或像素对比；五页及明细页后续仍需按 432×960 参考图在模拟器/真机截图校准，状态栏差异继续由 Android System UI 提供。详细页面实现、未解决差异与提交见 `docs/development/CODEX_DEV_LOG.md` 和 Git 历史。

## 30. 2026-09-25：六页最后一轮视觉校准（已真机验证）

按 `docs/ui-reference` 六张参考图做最后一轮纯视觉微调，改动全部落在 `app/src/main/java/com/autoledger/ui/`：字号层级（新增 `headlineMedium` 承接金额）、底部栏（吃 `navigationBars` inset，修掉「记一笔」被手势条压住）、公共组件（`SegmentedControl` / `LedgerSwitch` / `CategoryBadge` + 分类字形与配色）、六页的卡片高度、顶部留白、间距与圆角。统计与账单的分类图标**按排名取图标导致与分类名错位**的缺陷一并修掉，四处分类徽标统一为参考图的字形样式。预算页把「新增规则」移入标题栏胶囊。未改动 ViewModel、Repository、Room、通知监听、识别分类、预算预警与统计计算。

`assembleDebug` 通过，APK `app/build/outputs/apk/debug/app-debug.apk`。Pixel 6 AVD `autoledger_test`（1080×2400）安装后逐页截图，缩至 432×960 存档 `docs/verification/2026-09-25/`，六页与导航、ViewModel 绑定均在设备上走查通过（第 29 节「本机没有 Android Emulator」已过期）。已知未闭合差异：预算页参考图的进度条/已用剩余与统计页「预算内」标签需要 ViewModel 新增数据源，属业务层，本轮禁止修改故未做；设置页参考图把分组标题放在卡片外并带字母徽标，本轮按要求只统一间距/字体/开关/圆角，未重排结构。详见 `docs/development/CODEX_DEV_LOG.md`。

## 31. 2026-09-25：自动记账核心能力审计与增强

**审计结论**：改之前支付宝与银行卡**完全不支持**（`ParserRegistry` 与 `SUPPORTED_PACKAGES` 都只有 `com.tencent.mm`）；自动分类只有「金额+时段规则」和「金额启发式」两条信号，**没有商户维度**；分类反馈学习只在勾选「用于以后」时触发且学的是弱键（金额+时段），用户在明细直接改分类不留任何痕迹；微信增强识别读不到金额是因为 `AccessibilityNodeAdapter` **不读 `contentDescription`** 且金额正则只认 `¥` + 两位小数。

**改动**：新增 `util/MoneyParser`（金额形态解析 + 上下文评分 + 时间/日期/尾号/单号/余额排除 + 歧义判定，分不出高下就不猜）、`KeywordCategoryTable`（关键词→分类，最长匹配，无兜底）、`MerchantNormalizer` + `merchant_category` 表（历史商户映射）；`TransactionClassifier` 改为**用户规则 → 历史商户 → 关键词 → 金额启发式**四层，启发式只在完全没有商户时启用，全部落空即未分类；仓库在有商户时无条件学习商户映射（金额规则仍需显式勾选）。新增 `AlipayParser` 与**不绑定任何银行**的 `BankPaymentParser`（差异只压在 `PREAMBLE` 包名白名单与 `EXTRA_COMPLETION` 两个常量里），两者共用三道闸：有交易动词、金额唯一且紧前面是完成态短语、方向唯一——任一不过进待确认，连交易动词都没有才 `Ignore`。`PaymentParser` 承担自己的 `packages` 与 `isEnabled`，监听白名单与渠道开关不再有第二份列表。无障碍侧读全树（`text` + `contentDescription`），提取失败且 `BuildConfig.DEBUG && debugModeEnabled` 时转储节点树（`ACCESSIBILITY_DUMP`），Release 不落库。

**数据库 v8→v9**：只新增 `merchant_category`，不动既有数据，学习只影响之后的交易。

**验证**：`assembleDebug` 通过；JVM 188 个、instrumentation 13 个（Pixel 6 AVD）全部通过，含新的 8→9 迁移与 v1→v9 全链路迁移。

**仍然做不到的**：微信自动分类的天花板是「通知里不带商户名」，关键词与历史映射都以商户为键，不补商户就无从匹配；支付宝/银行卡无真机样本，规则是「闸」不是「已验证句式」，`PREAMBLE` 包名未经真机核对；增强识别端到端仍待真机验证（转储就是为拿第一份 UI 树样本准备的）。详见 `docs/development/CODEX_DEV_LOG.md`。

## 32. 2026-09-25：自动归类规则（用户可管理的最高优先级分类规则）

新增 `auto_category_rules` 表（**Room v9→v10，纯 CREATE TABLE**，老账单/分类规则/商户映射/预算三表一条不动，`schemas/10.json` 已导出）。字段：`name`、`matchField`(SOURCE/MERCHANT/TEXT)、`matchType`(EXACT/STARTS_WITH/CONTAINS)、`matchValue`、`transactionDirection`(ANY/EXPENSE/INCOME)、`targetCategoryId`（**列名按需求，值是项目已有的 `Category` 枚举名，不是另一套 id**）、`enabled`、`priority`(默认100)、`createdAt/updatedAt`。

**分类链路变为五层**：自动归类规则 → 金额+时段规则（原有，未删未降级）→ 历史商户 → 关键词 → 金额启发式（仅无商户）→ 未分类。命中自动归类规则即采用，后续层不再参与；`categoryOrigin="AUTO_RULE"`，明细显示「自动归类」，**仍是推测**（`userConfirmed=false`）。收入/退款/转账只跑自动归类这一层（新增 `lowerLayers`），不命中保持未分类。

`AutoCategoryRuleMatcher`：输入 `Subject(source, merchant, text, direction)`；归一化**两侧共用**（全角→半角、去全部空白、英文小写，中文原样）；排序 `priority DESC → EXACT>STARTS_WITH>CONTAINS → matchValue 更长 → createdAt ASC`，停用规则不参与；`EXPENSE` 规则不接退款/转账/方向未知。求值写成条件列表 `.all()`，为多条件留了扩展点（真正支持任意条数需加子表+迁移）。

**入口**：设置 → 自动记账卡片内「自动归类 / 根据来源、商户或交易文本自动分配分类」→ `AutoCategoryRulesScreen`（卡片 + 启停 + 编辑/删除 + 右上角新增）→ `AutoCategoryRuleEditorScreen`（新增编辑共用，预填走 query 参数）。**注意：本项目 `SOURCE` = 通知包名**，需求里「来源 包含 暨南大学」的例子在本项目对应「交易文本」字段，编辑页已写明这一点。

**手动改分类 → 创建规则**：`LedgerViewModel.setCategory` 先 `find(id)` 读改前状态，再调纯函数 `buildAutoRuleOffer`；三条件（原本未分类 + 非手动 + 拿得出商户/来源）同时成立才弹「以后自动归类类似交易吗？」，**创建规则 / 仅这一次**，点「创建规则」只带预填跳编辑页，**确认保存才落库**。

**验证**：JVM 226 个（+38，含 `AutoCategoryRuleMatcherTest` 22、`AutoRuleOfferTest` 7）、instrumentation 14 个（新增 9→10 迁移测试 + 全链路改 v1→v10）全部通过；AVD 上把「设置 → 自动归类 → 新增 → 保存 → 列表显示」整条走通。**未端到端验证**：提示对话框（`cmd notification post` 是 shell 包名，被来源白名单正确拦截，无法伪造微信通知），该路径由单测覆盖。未改任何解析器、预算、学习、手动记账与账单编辑逻辑。详见 `docs/development/CODEX_DEV_LOG.md`。

## 33. 2026-09-25：品牌改名与启动图标

对外显示名改为 **误解记账**（`strings.xml` `app_name` + 设置页品牌胶囊/说明/版本页脚 + 调试日志剪贴板标签与导出头 + 两个服务 label）。**`applicationId` / `namespace` / 包名 `com.autoledger` / 类名 / `Theme.AutoLedger` 全部未动**，`aapt dump badging` 确认 `package`、`versionCode=6`、`versionName=0.5.0` 不变；`android:label` 仍引用 `@string/app_name`，未硬编码。

启动图标源图 `D:\误解记账图标.png`（1254×1254，满幅人物 + 底部四字，黄底 `#FEE11A`）。**先量再切**：非黄像素最远半径 头部 641.9px / 底部文字带 721.0px（临界）/ 全部 780.9px；取临界落到 66dp 安全圆 → 图幅 57.39dp，代回校验关键内容 33.00dp、全部内容 35.74dp < 72dp mask 半径 36dp，**圆形/圆角/Squircle 任意 mask 都不切头不切字**。底色取四边中位数 `#FEE11A`，与源图边缘色差 ≤3/255，合成无接缝。

资源：`mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png`（满铺方图 48/72/96/144/192）、`ic_launcher_round.png`（黄底+缩放，内容半径 0.44N）、`ic_launcher_foreground.png`（108dp 画布 108/162/216/324/432，透明边距+居中图）；`mipmap-anydpi-v26/ic_launcher.xml` 改指 `@mipmap/ic_launcher_foreground`（原深绿矢量 `drawable/ic_launcher_foreground.xml` 已删），新增 `ic_launcher_round.xml`；`values/colors.xml` 背景 `#1B5E20`→`#FEE11A`；Manifest 补 `android:roundIcon`。

验证：`aapt` 确认 label=误解记账、全密度 icon 解析到 anydpi-v26、`ic_launcher_background=0xfffee11a`；**卸载后全新安装**清掉图标缓存，抽屉节点文本 `误解记账`、单元格像素统计黄色 19.6% / 旧深绿 0.0%；`assembleDebug` 成功，JVM 226 + instrumentation 14 全绿。APK `app/build/outputs/apk/debug/app-debug.apk`。详见 `docs/development/CODEX_DEV_LOG.md`。

## 34. 2026-09-26：启动图标更新为极简笔记本

图标源图换为 `D:\误解记账图标.png`（1254×1254，奶油圆角方块 + 绿色线圈笔记本 + 金色星光，设计终稿）。第 33 节的黄色人物图标资源与 `#FEE11A` 底色本轮已被全部覆盖，以本节为准。**包名 / applicationId / namespace / 业务逻辑未动**。

- **量法沿用第 33 节**：绿色主体最大半径 = 图宽 47.5%，取 66dp 安全圆 → foreground 图宽 69.43dp（108dp 画布），绿色主体恰落 33dp，任意 mask 不切主体；超出 mask 的只有近白方块边角，裁切不可见。
- **资源**：五档 `ic_launcher.png`（满铺方图）、`ic_launcher_round.png`（`#FDFCFD` 圆底 + 缩放图，内容半径 0.44N）、`ic_launcher_foreground.png`（透明边距 + 居中图）原位替换；`values/colors.xml` `ic_launcher_background` → `#FDFCFD`（源图边距中位数）；`mipmap-anydpi-v26` XML 与 Manifest 引用原本即正确，未改。
- **验证**：`assembleDebug` 通过，全密度 icon 解析到 anydpi-v26、背景色 `#fffdfcfd`；AVD 抽屉逐像素核对与源图一致、无裁切。主屏 dock 预测位图标外的彩色环是 launcher 对 Predicted app 的装饰（Gmail 同样有粉环），非资源问题。详见 `docs/development/CODEX_DEV_LOG.md`。

## 2026-09-26 数据迁移 Phase 1
- 审计确认 Room v10（9个用户/诊断表）、Category枚举、DataStore设置；没有已有CSV导入导出，也没有外部账单样本。
- 新增 portability/ExchangeModels、ExchangeFiles；设置→数据与备份四模块，导航已接入。SAF流读写放IO，无存储权限。
- assembleDebug + testDebugUnitTest 通过（226个既有测试）。尚在分阶段开发，不宣称完整功能已可用。
- 后续：CSV、长图、版本化ZIP备份、事务合并恢复、映射导入与实机验证。金额保持BigDecimal，不改通知/分类/预算算法。


## 2026-09-26 数据迁移 Phase 2
CSV导出完成：9列、UTF-8 BOM、RFC4180跨行/引号处理、SAF保存、自定义起止日期与快捷范围。assembleDebug及230个JVM测试通过；新增4个CSV边界测试。未更改交易计算口径。


## 2026-09-26 数据迁移 Phase 3
账单长图按数据绘制1080px宽、每页最多32笔，逐张释放Bitmap；复用MonthTotals收支退款口径、分类推测标记、范围汇总和完整月预算。FileProvider限制为bill_images目录；系统Share Sheet及Android29+ MediaStore保存，无新增存储权限。assembleDebug和230个JVM测试通过；图片视觉及26-28兼容保存仍待最终校准。


## 2026-09-26 数据迁移 Phase 4
BackupManager/BackupFormat完成：wjbackup为ZIP+11个JSON，backupFormatVersion=1，数据库版本来自实际连接；备份交易/待确认/预算/分类字典/三类规则/商户映射/预警历史/设置，剥除原通知与通知标识。每文件SHA256与总解压64MB限额、关联校验。使用缓存Gson2.10.1(Apache-2.0)，独立实现。assembleDebug通过，234个JVM测试通过。恢复入口下一阶段接入。

## 2026-09-26 数据迁移 Phase 5
合并恢复与预览已接入；账单和预警规则ID重映射，不覆盖本地冲突项。Room v10→v11仅新增restored_settings：恢复设置与用户表在同一事务提交，恢复后设置以该行作为持久化权威值，现有设置入口同步写入，避免Room与DataStore双写半成功。234个JVM测试和18个Android instrumentation测试通过，覆盖完整空库恢复、重复合并、关联重映射、异常回滚、10→11迁移。未改通知、自动分类优先级与预算计算。


## 2026-09-26 数据迁移 Phase 6-7（CSV 导入闭环与写库验证）
**导入管线**：选文件 → 解码（UTF-8 / UTF-8 BOM / GB18030，显式指定优先）→ `CsvColumnDetector.findHeader` 找真实表头 → 列别名自动识别 → 用户确认字段映射与未知方向处置 → 转 `CanonicalImportTransaction` → 预览（笔数 / 方向分布 / 无法识别 / 可能重复 / 样例）→ 重复检测 → 外部分类映射 → 用户确认 → `ImportRepository` 事务批量写入 → 结果报告。**选文件不写库**，任何一步都可退回。

**统一模型**：所有来源（Generic CSV、微信、支付宝、钱迹、一木、随手记、鲨鱼、未来银行）都转 `CanonicalImportTransaction`，Adapter 不直接写 Room，写库只走 `ImportRepository`。

**Adapter 状态**：通用 CSV、微信账单、支付宝账单已实现（微信/支付宝依据公开字段名实现，**待真实样本验证**）；钱迹 / 一木 / 随手记 / 鲨鱼只建框架 + 通用 CSV 兜底，`canHandle` 恒 false，不冒充已识别。

**重复检测**：外部单号指纹 + 时间/金额/方向/归一商户内容指纹，跨批次同集合判重；默认跳过，用户可选全部导入（换新指纹避撞唯一索引，不静默产重复账）。

**列别名约定**：「商品 / 商品说明」进商品描述列并作自动分类关键字，不进商户；「商家订单号」不抢占「交易订单号」；表头比对剥掉「(元)」「/元」单位。

**验证**：JVM 262 个、instrumentation 29 个全绿；导入写库 11 例覆盖整批事务、失败整批回滚、判重不写库、跳过/保留重复、分类映射与自动规则回落、进度回调，全部跑 in-memory Room。`assembleDebug` 通过。详见 `docs/development/CODEX_DEV_LOG.md`。

## 2026-09-26 数据迁移 Phase 6
通用CSV链路已实现：编码检测与手选、表头扫描、可编辑字段映射、分类映射、预览、问题分页、重复提示、确认后事务写入。稳定指纹结合秒级时间/金额/方向/规范商户及来源域交易单号，默认跳过；全部导入用独立指纹。扩展MoneyParser的单元格方法不改变通知识别。251个JVM测试（含5万行解析）和assembleDebug通过。用户追加xlsx真实样本及独立ImportBillScreen要求，将在Phase7纳入Android端Workbook解析、自动来源识别，样本不写正式库。


## 2026-09-26 数据迁移 Phase 7（追加 App 内 XLSX 导入）
新增独立ImportBillScreen：设置→数据与备份→导入账单，自动识别/微信/支付宝/Excel CSV选择；SAF直接读流，自动表头、工作表、预览、分类映射，确认后事务入库。WorkbookImportReader在Android内解析OOXML共享文本、稀疏单元格、1900/1904日期、数值，禁止公式和外部XML；旧xls/加密工作簿明确不支持。用户提供微信xlsx158行、支付宝GB18030 csv12行只用于测试，不作为主APK资源，不写正式库。微信原支出即使状态已退款仍保持支出，独立退款7笔单列。289个JVM测试和31个Android instrumentation测试均通过、0跳过；Android上真实样本写入仅使用独立内存库，重复导入158笔全部跳过。编译成功。测试样本位于构建目录、不会提交。


## 2026-09-26 数据迁移 Phase 8
钱迹/一木/随手记/鲨鱼均有独立Adapter入口，明确仅走通用Excel/CSV映射，不根据未验证的状态猜退款。公开官网核对不足以确定完整字段规范，依据记录在docs/development/IMPORT_FORMAT_COMPATIBILITY.md。290个JVM测试及assembleDebug通过；四来源回退语义已测试。


## 2026-09-26 数据迁移 Phase 9：最终验收与交付
0.6.0/versionCode7/Room11。最终assembleDebug、293个JVM测试、31个instrumentation测试通过（均0失败0跳过）；完整1→11和10→11迁移、备份损坏/版本/数量校验、提供样本Android解析、事务回滚及重复导入覆盖。APK签名v2有效，大小19203239字节，SHA256 D17BE4B6152B159FD0ABE7AD792C4974D9BC876868A1F53BCAC33809B80239A4。路径app/build/outputs/apk/debug/app-debug.apk。
模拟器SAF亲测：微信xlsx158笔预览/支付宝csv12笔预览，未确认写入提供样本；独立人工CSV2笔确认导入，再次0成功2跳过；PNG视觉检查、保存相册、系统分享面板、CSV带BOM导出2笔、wjbackup导出校验和全部匹配、合并恢复0新增2保留。主APK无样本文件，AndroidRuntime无崩溃。长图可选页预览及SAF保存，26–28保留逐页保存路径。
文档：docs/development/DATA_PORTABILITY_REPORT.md覆盖28项交付要求；IMPORT_FORMAT_COMPATIBILITY.md区分真实样本与通用框架；docs/verification/2026-09-26-portability/results.json保存测试计数和证据，不保存真实账单内容。
未验证：OPPO新版本文件交互、旧Android保存交互、第三方真实文件。旧xls、加密Excel、外层ZIP不支持。下一步真机文件导入验收，不将本轮文件导入成功解释为通知捕获问题已修复。


## 2026-09-26 分类学习（会学习用户分类习惯的自动分类）

**一句话**：用户手动改过的分类会成为学习证据，同一交易对方反复选同一类且证据足够稳定后自动套用；用户自己摇摆时不自动分类。全部本地运行，不联网、不调任何 AI API。

**数据结构**：`category_learning_events`（Room v12 新增，**一笔账最多一条证据**，`transactionId` 唯一索引 + `(merchantNormalized, direction)` 索引）。`evidenceSource` 取 `USER_EDIT / USER_CONFIRM / USER_MANUAL / MIGRATED`。旧的 `merchant_category` 不再参与决策，其 `hitCount` 在迁移时搬成等量证据（方向推定为 EXPENSE，合成负数 transactionId）。

**什么会产生学习**：用户改分类、用户确认系统建议、用户手动记账时自己选的分类。**什么不会**：通知自动入账、导入账单自带的分类、系统自己的推测结果——**自动结果绝不能回流成证据**，否则一次误判会自我强化。导入只**读**学习结果，不写。

**阈值（`CategoryLearningPolicy` 集中定义）**：证据总数 ≥3、主分类次数 ≥3、占比 ≥0.80、领先第二分类 ≥2，四条全满足才自动套用；档位 `LEARNING / MEDIUM / CONFLICT / HIGH`。

**分类优先级（新）**：`AUTO_RULE`（用户写的规则）→ `RULE`（金额+时段）→ **`LEARNED`（高可信习惯）** → `KEYWORD` → `HEURISTIC`。个人习惯排在关键词之前——用户长期把某商户归为数码，不该被内置词表顶掉。

**方向分开学**：同一个人「我付给他」与「他转给我」互不影响（`(商户, 方向)` 分开统计）。

**商户归一**：`MerchantNormalizer` 新增支付渠道处理——`支付宝-瑞幸咖啡` 学真实商户，整串就是渠道名（微信通知标题就是「微信支付」）则返回 null 不学，无分隔符的写法不猜。改商户或删账单时同步清理/更新证据。

**开关与页面**：设置 →「自动记账」有 `学习我的分类习惯`（默认开）与 `分类学习` 管理页；关闭后**既不学也不用**（只关写入却继续套用是不诚实的），已有证据保留。管理页可「忘记某个交易对方」或「清除全部学习记录」，都只删证据，账单/规则/预算不动。

**备份**：完整备份新增 `category_learning.json`，**backupFormatVersion 仍为 1**；当前版本读取没有该文件的旧备份时按空学习数据处理。恢复时证据的 transactionId 跟随账单重映射。普通 CSV 导出不含学习数据。旧 App 对文件清单执行严格校验，因此**不承诺旧 App 能读取新版备份**。

**真机已验证**：3 次手动分类 → 高可信；导入无分类的同名账单 → 自动归类，来源显示「历史习惯」；导入不产生证据；忘记后账单不变。详见 `docs/development/CODEX_DEV_LOG.md`。

**仍未做**：相似历史交易模糊匹配（预留接口）、LLM fallback（不做，隐私与必要性都不成立）、跨设备同步（不打算做）。

## 2026-09-27 开发者声明与开发者留言

设置页最后一个正式设置项（版本页脚之上）新增 **开发者声明**，进入 `ui/developer/DeveloperStatementScreen`：四节正文（关于误解记账 / 关于你的数据 / 关于自动分类 / 其他说明），每节一张卡片，可滚动。

正文末尾是行内链接 **查看更多 →**（蓝色 `LedgerLink = #1A6FE0`，只用于链接，不动主题 Accent；触控区约 48dp，TalkBack 识别为按钮），点击进入 `ui/developer/DeveloperMessageScreen`（标题「写在最后」）。

**留言正文**来自 `docs/developer-message.txt`，**逐字节**复制到 `app/src/main/res/raw/developer_message.txt`，内容未做任何修改（两处 SHA256 相同，APK 内资源亦逐字节相同）。运行时显式按 UTF-8 解码，兼容 BOM，显示时把 CRLF 归一成 LF；**归一化只作用于展示文本，资源文件保持原样**。不放进 `strings.xml` 是为了避免中文引号、破折号等字符的大量转义。App 运行时不访问开发机路径，正文随 APK 打包。

导航：设置 → 开发者声明 → 写在最后，返回键逐级正常。只读页面，无 Room / DataStore / 网络 / 存储权限，无数据库变更。

测试：JVM `DeveloperMessageTest` 锁「逐字节一致 + 解码只改行尾 + 无乱码」；instrumentation `DeveloperMessageResourceTest` 走真实资源系统验证可读与中文完好。

## 2026-09-27 自定义分类（并行数据层）

**架构**：`Category` 枚举**不改**，新增 `CustomCategoryEntity` 平行表 + `TransactionEntity.customCategoryId` 可空列（null=走内置，非 null=展示优先）。Room v11→v13，纯新增表与列，不 drop 不清库。选自定义分类的账单 `category` 填兜底 `OTHER`，真分类看 id，因此统计/备份/删除改绑仍沿用原来那一列的语义。

统一展示用 `CategoryOption`（`BuiltIn` / `Custom`）：UI、统计、明细、CSV 导出、账单长图都从 `CategoryOption.forTransaction` 还原，分组键是解析后的选项——否则两个自定义分类都会被并进「其他」。

**删除（唯一写入口 `CustomCategoryRepository`）**：先查 `usageCount`；0 → 二次确认直接删；>0 → 必须选替换目标，`replaceAndDelete` 在**一个事务**里改绑全部账单再删分类，故障注入验证整体回滚。改绑只动两列，不碰 `userConfirmed` / `categoryOrigin`。**账单一条不丢**，无外键 CASCADE（恢复要重映射 ID）。删除对话框在用量查回来前不弹，避免读到上一次别的分类的计数。

**分类学习边界**：自定义分类**不产生学习证据**、不写金额规则、不提示建自动归类规则——证据表存的是枚举，照常记录会把这笔记成「其他」的习惯，用不成立的结论污染自动分类。

**备份**：`BackupSnapshot.customCategories` 为可选成员（默认空），新增 `custom_categories.json`；**`backupFormatVersion` 保持 1**，当前版本读取没有该文件的旧备份时按空分类处理，`databaseVersion` 区间放宽到 `10..13`。恢复先按名字（忽略大小写）合并分类，再建 `oldId→newId` 映射改账单 ID；指向不存在分类的账单**只清 id 不丢账单**，且清理在 `validate` 之前。旧 App 会严格比对文件清单，**不保证向前读取新版备份**。

**真机已验证**（DB v13）：分类管理页、新建、记一笔选择器出现并选中、保存后 `category=OTHER + customCategoryId=1` 且学习证据仍为 0、明细显示分类名、删除时提示「正在被 1 笔账单使用」→ 选餐饮改绑 → 分类删掉账单仍在、改名后 id 不变且明细显示新名。备份/恢复由 13 个 instrumentation 覆盖，未在真机手跑。

**已知限制**：自动归类规则的目标分类仍是内置枚举（§17）；分类学习不为自定义分类提供证据（§16）；`StatsSummary.confirmed` 这张未被 UI 使用的 Map 仍按枚举分组（自定义会落进 OTHER，但页面不显示它）。

## 36. 2026-09-27：最终发布前全面审计

基线 `83695ee`，Room v13 / App 0.6.0。完整结论见 `docs/development/RELEASE_AUDIT_2026-09-27.md`。

本轮修复三个明确问题：①账单从内置分类改成自定义分类、或清空分类时，同一事务删除旧的分类学习证据，避免旧习惯继续污染未来分类；②长图预览改用 `remember + LaunchedEffect`，图片仍在 IO 解码，消除 Compose lint 发布阻断；③补 Android 12+ `dataExtractionRules` 与 `fullBackupContent=false`，数据库、设置和文件不进入系统云备份/设备迁移。

最终验证：真实账单样本参与的 JVM 测试 353 个（0 失败、0 跳过）；instrumentation 57 个（0 失败、2 个因外部样本未打入 test APK 跳过，其余 55 个执行），覆盖 Room 1→13、事务导入/恢复、通知管线、自定义分类删除；`lintDebug` 0 error / 56 warning；`assembleDebug` 成功。APK `app/build/outputs/apk/debug/app-debug.apk`，19,428,307 字节，SHA-256 `2C516BD1DBFF1FE487C49B30896A1FB770504EF4F4CE115A08111DEA82F6DDB5`。

当前适合开发者本人长期试用，尚不建议直接公开发布。仍待真机验证：OPPO 最新微信支付通知为什么未进入监听日志、支付宝/银行通知真实格式、无障碍增强识别、系统通知预警，以及真机卸载重装后的完整备份恢复。`.xls`、加密 Excel、账单 ZIP 暂不支持；自定义分类暂不参与学习/自动规则；通知去重只保证完全相同通知不重复。当前 App 没有 INTERNET、存储、MANAGE_EXTERNAL_STORAGE、前台服务、开机或精确闹钟权限，不上传交易数据。

## 2026-09-27 自动记账识别与分类链路升级

参考项目源码已落地 `docs/reference-source/`（**只读参考，已加入 .gitignore，不随本项目提交**）；设计文档 `docs/development/AUTO_BOOKKEEPING_REDESIGN.md` 含逐行复核记录（§17）与实施状态（§18）。

**捕获**：`NotificationExtractor` 补齐 `tickerText` 与 MessagingStyle messages（内层键实测是 `text` 而非 `EXTRA_TEXT`，两键都试）。
**聚合**：新增 `GroupedNotificationResolver`——摘要无金额时枚举同组子通知，**只认同 `groupKey`、遍历全部、不做同包时间回退**（回退会把别的交易的金额安到这笔上）；`NotificationProcessor` 对展开出的每条子通知各跑一遍完整解析。
**信号**：新增 `PaymentSignal`，复用 `TransactionPatterns.COMPLETION` 作为「完成态」定义，噪声词**只在没有强信号时**生效（真回执里有「已优惠」）。
**金额**：微信金额支持千位逗号但**只在严格三位分组时**；无分隔符的大额照旧支持（两条分支并存，缺一条就会漏账）。
**商户**：新增 `WeChatPaymentResultExtractor`（普通支付结果页）与 `PaymentEventCorrelator`。**通知先入账、无障碍事后补缺失的商户**——无障碍要用户开启且恰好停在结果页，把入账押在它身上会让每笔支付都卡在待确认。只补空、候选不唯一就不补、绝不新建第二笔。
**去重**：指纹唯一索引不变；摘要展开天然幂等（用子通知自己的身份字段算指纹）。**明确不做**「X 秒内同额即同一笔」——两笔 ¥9.00 奶茶必须各记一笔。
**分类**：**金额启发式已删除**（`2.00–3.00 → 交通`、`中午 ≤100 → 餐饮`）。无商户、无关键词 → 未分类。关键词表补了面馆/小面/糖葫芦/茶饮/烧烤/火锅/饭店/甜品/蛋糕/面包/烘焙/停车/ETC/共享单车等通用品类词。

优先级：`AUTO_RULE` → `RULE` → `LEARNED` → `KEYWORD` → 未分类。（`HEURISTIC` 与 `MERCHANT` 是历史值，老账单仍能显示，但不再产生。）

**验证**：JVM 391、instrumentation 71 全绿；lint 0 问题；assembleDebug 通过；模拟器冒烟正常。Room schema 未动。

**真机待验证**：支付结果页无障碍树里商户的呈现形式、`[N条]` 的 N 语义、真实通知的 `FLAG_GROUP_SUMMARY` 位、微信是否会更新同一通知（若会，当前会记两笔——已知限制，宁可多记也不吞真实消费）。

## 2026-09-27 关键词表扩充（340 → 722）

本轮只动 `KeywordCategoryTable` 与它的测试，**匹配器、分类优先级、金额规则、学习、去重、通知链路一律未改**（最长匹配优先 + 同长按 `ENTRIES` 声明顺序，规则原样保留）。

**规模**：340 → **722** 条，各分类 餐饮 86→204、交通 46→99、购物 51→101、娱乐 39→72、生活缴费 17→34、医疗 25→39、教育 19→40、住房 13→24、旅行 13→39、数码 31→70。用 `git show HEAD:` 做过词集差异：**丢失 0、跨分类移动 0、同词多分类 0**。上一轮整体重写词表时曾静默丢掉 17 个词（食堂/早点/早餐/塔可/租车/食品店/横店影城/大地影院/文具/青年旅舍/航旅/苹果/apple/一加/魅族/oppo商城/vivo商城）而当时无测试发现，这 17 个已恢复，并**以商户名形式写进独立语料**，再删就会变红。

**设计取向**：召回靠**通用行业词**而不是完整店名——`江西小炒` 由 `小炒` 命中、`广州地铁` 由 `地铁` 命中、`喜姐炸串` 由 `炸串` 命中。因此 `江西小炒`、`广州地铁` 这些串**故意不在表里**（已验证 APK 的 dex 中确实不含它们）。危险词未进表：`店`/`公司`/`服务`/`生活`/`中心`/`科技`/`商贸` 都不单独决定分类，有断言钉死（`broadWordsThatMustNeverBeKeywordsStayUnknown`）。高歧义词一律用完整形式：`中国移动`/`中国联通`/`中国电信`，不出现裸的 `移动`/`联通`/`电信`；`视频` 已删除，娱乐召回改由 `腾讯视频`/`爱奇艺`/`优酷` 承担，`视频监控安装` 断言为未分类。

**度量**：独立语料 337 条（**不是从词表派生**，来源是真实账单风格的连锁品牌、姓氏小店、地区前缀、门店后缀、括号横杠、中英混排和 18 个应落未分类的名字），三项指标分开统计：**正确 337/337 = 100%，未分类 0%，错分 0%，未知样本被误分类 0**。基于词表派生的 `KeywordCoverageTest` 178 条同样全过——它自证不了泛化，所以只当回归网用。

**已知归属交叉点**（写出来而不是假装不存在）：`南方航空机票` 判成**交通**而非旅行——`南方航空` 4 字长于 `机票` 2 字，最长匹配先命中，这是上一轮就把「南方航空 → 交通」定下来的结果，本轮按「优先保持已确定规则」未改，已加断言；`三星级酒店` 靠**旅行排在数码之前**保住旅行；`苹果官方商城`/`魅族专卖店` 靠更长的品牌组合词压过 `商城`/`专卖店`（表里既有约定，`苹果专卖店`/`联想专卖店` 本来就是这么处理的，本轮补齐 8 个手机品牌组合词）。

**验证**：JVM 407 全绿（0 失败、2 跳过）；instrumentation 74（0 失败、2 跳过）；`lintDebug` 0 error / 56 warning，**classify 包零告警**（45 条来自 `libs.versions.toml` 的依赖升级提示，其余为既有清单与图标资源）；`assembleDebug` 成功，APK 19,428,307 字节，SHA-256 `E82073CCEAAD46FDDF5CD33D70CF0DDCA9C144620886C83CD09EE73987EE9BE4`。已解包 dex 确认新词真的进了产物。

**剩余最大缺口**：词表仍是**子串匹配**，没有词边界概念，所以 `出行用品`/`视频监控安装` 这类同形异构的复合词只能靠「宁可未分类」或「写进已知边界」处理；再就是同一品牌跨品类（三星既做手机又做酒店保险）只能靠声明顺序，品类再细就要动匹配器——本轮明确没动。

## 2026-09-27 自动记账权限入口统一（FULL / BASIC / UNAVAILABLE）

自动记账要跑完整，靠的是**两项**权限：通知使用权负责发现交易，增强识别（无障碍）负责补通知里缺的商户与金额。此前设置页把「通知访问权限」放在自动记账卡片顶部、「增强识别（可选）」另起一张卡片放在下面，两项核心权限被拆成两个地方——用户看不出它们属于同一件事。

**改动**：把两项合成自动记账卡片最顶部的「核心权限」组，下面依次是总开关、来源、分类三组。删掉了原来那张独立的「增强识别（可选）」卡片（它的 app 侧开关移到「使用增强识别」，与权限本身区分开），并删掉 `SettingsScreen` 里私有的 `rememberAccessibilityEnabled`，改用提到 `ui/common/AccessibilityAccessUi.kt` 的共用版本。

**状态三级**（`util/BookkeepingPermission.kt`，纯函数、JVM 可测）：

| 通知访问 | 增强识别 | 状态 | 文案 |
|---|---|---|---|
| 关 | 任意 | `UNAVAILABLE` | 自动记账不可用 / 请先开启通知访问权限 |
| 开 | 关 | `BASIC` | 可以自动记录部分交易，但部分商户、金额和自动分类可能无法识别 |
| 开 | 开 | `FULL` | 通知监听与增强识别均已开启，可获得更完整的商户、金额和自动分类信息 |

`UNAVAILABLE` 的判定**不看增强识别**：增强识别是补充通知里缺的信息，通知本身读不到就无从补充。权限状态**每次 ON_RESUME 从 `Settings.Secure` 重读**（`NotificationAccess.isGranted` 比包名、`AccessibilityAccess.isServiceEnabled` 比完整 ComponentName），`basicModeNoticeSeen` 只决定提示弹不弹，绝不作为权限事实来源。

**总开关交互**：通知权限未开时拨总开关 → 弹「自动记账需要通知访问权限」，**开关不打开**；通知开、增强关 → **允许打开**并一次性提示基础模式（`basic_mode_notice_seen` 记在 DataStore，**不放进 `AppSettings`**，以免跟备份格式走；也未新增 Room 字段）。增强识别关闭**绝不**把总开关强制关掉。总开关开着但通知权限缺失时，开关下方显示红色提示，不假装已经能自动记账。

**`ACTION_ACCESSIBILITY_DETAILS_SETTINGS` 实测结论**：本服务详情页那一级**必然失败**——它要求签名级权限 `android.permission.OPEN_ACCESSIBILITY_DETAILS_SETTINGS`，普通应用启动时抛 `SecurityException: Permission Denial`（API 34 实测）。实际落地的是 fallback 的无障碍设置总列表。代码里的 `SecurityException` 捕获就是为它准备的，不是防御性冗余。

**验证**：JVM **417**（0 失败、2 跳过，新增 10 条纯逻辑用例覆盖 Case 1–6、8）；instrumentation **74**（0 失败、2 跳过）；`lintDebug` 0 error / 56 warning。**Case 7（从系统设置返回后即时刷新）用模拟器冒烟验证**：`adb` 改动系统侧权限后切回前台、不杀进程，未开启→已开启即时翻转；共取 9 张截图留证（临时文件，验证后已删）。按钮指向也实测：`UNAVAILABLE` → `NotificationAccessSettingsActivity`，`BASIC` → `AccessibilitySettingsActivity`；两行整行可点，各自路由正确。

**未改动**：Manifest（未新增任何权限，`INTERNET`/`MANAGE_EXTERNAL_STORAGE`/`READ_SMS`/`SYSTEM_ALERT_WINDOW` 都没有）、Room version 与迁移、备份格式、导入导出、预算、统计，以及 capture / parse / enrich / correlate / dedup / classify / persist 全链路。

---

## 2026-09-28 支付宝链路修复：trace + 聚合预筛放宽 + 免密/自动扣款模板（v2）

**背景**：真机支付宝存在两类已确认问题——「完成支付但 App 完全无痕」（捕获链未知层丢失）与
「¥3.50 免密/自动扣款通知误进待确认」（parser bug，完成词在金额后面）。三方审阅结论见
`docs/research/ALIPAY_THREE_WAY_REVIEW.md`。本轮按「可观测 → 定位 → 最小修复」实施；
**不改** Room/迁移/备份/导入导出/分类/预算/统计，微信与银行解析器零改动。

**改动（3 个 commit）**：

1. `AlipayTrace`（chore: add debug payment pipeline trace）：支付宝链路 12 阶段 + 原因码的分阶段追踪，
   接线在 `NotificationProcessor` 各决策点。只对 `com.eg.android.AlipayGphone`、只写本机调试库；
   detail 只含 key 哈希前缀 / 字段存在清单 / 文本长度 / 金额候选数，**不含正文、商户、金额值**。
2. `GroupedNotificationResolver.paymentChildren` 预筛放宽（fix: process Alipay grouped notifications）：
   子通知筛选从「强信号 + 唯一金额」放宽为「唯一金额 + 非营销噪声」。支付宝的完成词常在金额后面，
   旧的强信号预筛会把「消费 ¥16」这类子通知整条滤掉，而走到展开的前提是摘要自身无金额可解析，
   于是一条真账无痕消失。微信/银行既有回归全绿；微信侧放宽后同样受益（子通知交给解析器判
   Unknown/NeedsReview，行为对照测试已固化）。
3. `AlipayRules` + `AlipayParser` v2（fix: recognize completed Alipay auto-pay）：支付宝专属规则——
   ①免密/自动扣款完成模板 `你在{商户}有一笔{N}元的免密/自动扣款支付` → 直接入账（HIGH，带商户）；
   ②非完成态拒绝：签约/授权/将于/将在/预计/即将/待扣款/扣款失败/余额不足出现在金额前文 → Ignore；
   ③交易型灰区（无动词但有唯一金额、非营销）→ 待确认而不是静默 Ignore。
   真实样本入库：`samples/2026-09-28-alipay-350-mypay.txt`（误解记账第一条支付宝真机样本）。
   `AlipayTrace.parseOutcome` 增加 UNSUPPORTED_TEMPLATE：家族文案但模板没接住时真机可见。

**验证**：JVM **442**（0 失败；新增 25 条：trace 隐私与阶段/原因映射、聚合新行为、¥3.50 fixture、
未来态/失败态/签约拒绝、灰区与营销边界）；instrumentation **74**（0 失败、2 已知跳过，模拟器实跑）；
`lintDebug` 0 error；`assembleDebug` 通过。微信回归（WeChatParserTest / 聚合既有用例）与银行回归
（BankPaymentParserTest）全绿。

**trace 用法（Phase 3 真机验收）**：设置页开「调试模式」→ 真机完成一笔支付宝支付 → 调试日志页看
`ALIPAY_*` 事件：有 `ALIPAY_NOTIFICATION_RECEIVED` → 沿阶段定位丢失层，精确修对应 gate；
完全没有 → 通知没到达应用（Listener/ROM 层）。**本轮未加 requestRebind/保活**（按指令：无断连证据
不提前上保活；若 trace 证明 Listener 断连，下一轮加 bounded requestRebind，有限重试、无高频看门狗）。

**下一步（Phase 3 → 4）**：OPPO Reno 10 真机验收——普通支付宝付款 / 带商户消费 / 免密自动扣款 /
微信银行回归；若 trace 证明通知层拿不到（支付宝把支付结果只放应用内消息），再实现 Alipay 无障碍
fallback（走 `PaymentEventCorrelator` → 只补字段不直接落库，通知+无障碍同一笔只记一条）。

---

## 2026-09-28 自动记账权限模型收口（取代 BASIC / FULL）

**产品结论**：增强识别不再是 App 内可选功能。自动记账的基础系统权限固定为通知访问与无障碍增强识别；Android 是否启用 `EnhancedCaptureService` 是增强识别能力的唯一真实状态。设置页只保留两项系统权限行和一个自动记账业务总开关。

**删除内容**：移除设置页“使用增强识别” Switch、`AppSettings.enhancedRecognitionEnabled`、`enhanced_recognition_enabled` 的读取/写入、`basic_mode_notice_seen` 及其一次性基础模式弹窗。旧 DataStore key 停止读取，不做危险迁移；旧备份 JSON 中多余的 `enhancedRecognitionEnabled` 字段由 Gson 安全忽略。

**状态与恢复**：`BookkeepingPermissionState` 只有 `READY / PERMISSION_INCOMPLETE`。两项权限同时开启才是 READY；任一缺失都明确提示。用户拨开总开关时即保存自动记账意愿，权限未齐则引导“去完成权限设置”；系统撤销权限不会篡改这项意愿，重新授权并返回 App 后通过既有 ON_RESUME 重读自动恢复。OPPO/ColorOS 详情页不可用时继续 fallback 到系统无障碍总设置，不申请 `OPEN_ACCESSIBILITY_DETAILS_SETTINGS` 或 `WRITE_SECURE_SETTINGS`。

**业务链路审计**：`NotificationProcessor`、微信/支付宝/银行 Parser、`PaymentEventCorrelator`、dedup 与 pending 路径原本都不读取增强识别 App 开关，没有发现“开启增强后替代或吞掉通知/转账结果”的分支。此次只去掉 `EnhancedCaptureService` 对旧 App 设置的二次闸门；系统启用服务后自动补充已有通知结果，自动记账总开关仍是唯一业务闸门。解析器、Room/Migration、备份格式、导入导出、统计、预算均未修改；Manifest 只改说明注释，未新增权限。

**验证**：新增/修改权限状态、服务业务闸门、旧备份兼容测试；全量 JVM 445（0 失败、0 跳过），instrumentation XML 72（0 失败、2 个提供样本未打入 test APK 的已知跳过），`lintDebug` 0 error / 56 warning，`assembleDebug` 成功。Android 14 冒烟确认：旧文案与第二个 Switch 均不存在；权限未完整/准备就绪正确切换；总开关意愿在撤销与恢复系统权限后保持；两项系统设置路由正确。APK：`app/build/outputs/apk/debug/app-debug.apk`，19,428,307 字节，SHA-256 `499975BE5B974C93AF1CCB20272A9AC2B37237CFEF5505E7641F8001D900499A`。

## 2026-09-29 商户字段独立展示 / 商户补全两条顺序 / 支付宝噪声过滤（Room v13→v14）

起因是同一轮真机反馈里的三件事：一笔 ¥24.90（实际是麦当劳）只显示「未分类账单」；
两条支付宝通知（`点餐用上，还能省一笔`、`昨日银行卡有支出，点此去查明细`）进了待确认。
按「只做必要改动、不整体重构」处理，三个 commit + 一次自查修正。

### 1. 分类与商户在账单里是两件事（`bcf3dd7`、`770d593`）

明细行原先在商户为空时依次退回备注 → **分类名** → `未分类账单`。分类本来就有左边的色块与右侧小字，
再拿它填商户位只会让人以为读到了商户。现在白色区域显示 **商户 → 备注 → `待补充商户`**（占位文案，
**永不写入 `merchant`**，占位时用弱色），长名 `maxLines=1 + Ellipsis` 不挤金额，展开详情看全。
`麦当劳` 案例在界面上的表现由此变成需求描述的 `[餐] 麦当劳 … ¥24.90`。

**清空商户是用户动作，不是空字段。** 只看 `merchant IS NULL` 分不开「还没人补过」与「用户要它空着」，
自动补全会把名字填回去。新增 `merchantEditedByUser`（Room **v13→v14**，`INTEGER NOT NULL DEFAULT 0`）：
用户改过或清空过即置 1，`fillMerchant` 与 `PaymentEventCorrelator` 双双跳过；`fillMerchant` 自己
**原样带过去**而不是清零。只改金额（商户位原样提交）不算动过。老行拿到 0，语义正是 v14 之前的行为。
备份 `databaseVersion` 区间 10..13 → 10..14；新增 v13→v14 迁移测试，1→14 全链改标 14。

来源显示改为可读名：`PaymentParser.displayName`（微信 / 支付宝 / 银行）+ `SourceName`，
界面与 CSV 导出共用同一份映射；技术包名留在调试日志页与指纹等诊断详情里。

### 2. 商户提取按证据分档，页面两种顺序都能补（`b85c490`、`770d593`）

**提取**：旧规则要求整页只有一条像名字的行，且含数字/括号一律排除——真实结果页有商品名、门店名、
支付方式，真实店名又常是 `7-11便利店`、`肯德基(天河路店)`。改为四档，取**第一档恰好一个候选**：
显式标签同行（`商户：遇见小面`）→ 标签与值的子/兄弟关系 → 品牌+门店的结构化合并
（`遇见小面` + `天河分店`，须紧邻同父且后段真是门店后缀）→ 唯一的弱候选。**同一档里两个候选仍然放弃。**
日期/时间/金额/单号/长数字串不是名字；按钮、推广词、以标签开头的行也不是名字。
不写死任何 viewId（真机树没有样本），`text` 与 `contentDescription` 一视同仁。

**顺序 B（页面先到）**：新增 `MerchantEvidenceStore`（内存、上限 16 条、有效期 10 分钟、
认领即消费、候选不唯一不补、**进程重启即丢弃**——不落盘是明确取舍，避免把支付结果页内容写到磁盘）。
无障碍读到商户而当下没有账单可补时先存证，`TransactionRepository.save()` 在账单入库那一刻认领并
复用既有分类器重新分类（不覆盖已确认分类、不写学习证据）。**证据路径的异常一律吞掉，绝不影响入账。**

**旧页面不再串账**：事件时间不再用「现在」，改为读页面上**显式标注**的付款时间（`付款时间 2026-…`）；
与当前相差超过匹配窗口就按旧页面忽略。匹配同时要求方向一致（支付结果页读到的是支出，
不能补到一笔同额收入上）。

增强识别的**计数类**诊断（`MERCHANT_NOT_EXTRACTED`、`MERCHANT_EVIDENCE_STORED`、补全成功/未匹配/旧页面）
改由「调试模式」控制而不是 Debug 构建——否则真机上看不到是哪一层吃掉了补全；含页面原文的节点转储
仍然只在 `BuildConfig.DEBUG`。

### 3. 支付宝推广与历史汇总退出待确认（`a44b36f`）

**先验证当前版本是否仍复现**：`昨日银行卡有支出，点此去查明细` **仍然复现**——它有方向词、没有金额，
而旧逻辑把「读不到金额」当成了「有一笔账等用户补金额」。改为：**完全没有金额形态、也没有任何完成态证据
→ Ignore**。金额歧义、金额不与交易动词绑定、被截断但写了「已完成」的真实回执仍然进待确认
（保护面与修复面同时有测试）。`点餐用上，还能省一笔` 在 v2 用截图可见正文**已不复现**（无方向词即 Ignore）；
它在 v1 进待确认说明解析器读到的文本里还有一个方向词，而截图看不到 title（截图只有入库保存的合并正文），
样本文件按「截图可见原文 / 未知字段」分别记录，测试对 title 取四种可能值分别断言，**不猜它是什么**。

新增 `AlipayNoise`（**只作用于支付宝来源**，不进全局词表——「昨日 / 账单 / 明细」在微信与银行通知里
都可能出现在真交易中）：推广词表 + 汇总判定，两条护栏是**完成态短语一律优先**（真回执带广告尾文
不能整条丢）与**金额被交易动词绑定**（`消费 ¥16`）时不按「提醒」丢弃。合计词（累计/合计/汇总/总额）
即使带金额也 Ignore；入口词（账单/明细/点此查看）需要时间范围词 + 无绑定金额，因为 `点此查看详情`
就在已验证的真机样本里。`支付宝消费券立减 ¥10` 从「进待确认」改为 Ignore。

聚合摘要路径未动：子通知枚举与逐条解析照旧，摘要无金额不会连带吞掉真实付款子通知；
指纹唯一索引与既有去重契约不变。`AlipayParser` v3；trace 新增
`PROMOTION_FILTERED` / `SUMMARY_FILTERED` / `NO_COMPLETION_EVIDENCE`，真机日志能区分「被哪一类规则丢掉」。
微信与银行解析器零改动。

### 验证

- JVM **488**（0 失败、2 跳过）；instrumentation XML **77**（0 失败、2 个外部样本跳过）——新增
  `migrate13To14` / `migrateFrom1To14`、真实 Room 上的「清空商户不被补回」「页面先到、账单后到认领商户」，
  以及**经由完整管线 + 真实 Room 跑两条截图样本**（既不建账单也不建待确认）与正向的免密模板入账。
- `lintDebug` 0 error / 56 warning（classify / capture / notification 三个包零告警）；`assembleDebug` 成功。
- **真实升级验证**：`git worktree` 从 `80673fa` 构建 v13 APK → 模拟器建库（`user_version=13`，2 笔老账）
  → 覆盖安装本版 → `user_version=14`、老账与分类原样保留、`merchantEditedByUser` 全为 0、进程存活、
  `AndroidRuntime` 无输出。验证后已移除 worktree。
- 模拟器界面验证（`docs/verification/2026-09-29/`）：`[餐] 麦当劳`、`[账] 待补充商户`、长店名不挤金额；
  展开详情「商户 麦当劳 / 来源 微信」；在编辑弹窗里**真实清空**商户后 `merchantEditedByUser=1`、
  行回到占位文案且分类保留；待确认页显示「来源 支付宝 · 解析器 alipay v3」。
  这些账单是用 sqlite3 注入的**视觉样例**，不是真实通知。
- **仍未验证**：真实微信支付结果页的 UI 树（提取规则仍是合成树单测）、支付宝噪声规则的真机投递、
  `merchantEditedByUser` 在「真机读到商户 + 用户已清空」这一组合下的表现、增强识别端到端。
- 已知既有行为（本轮未改）：`MigrationTest.migrateFrom1To14WorksInOneRun` 会删除并重建**应用自己的**
  数据库文件（`targetContext.getDatabasePath`），所以连跑 instrumentation 会清掉设备上的数据。

### 未改动

Room 迁移链除新增 v14 外未动；备份格式版本仍为 1（只放宽 `databaseVersion` 上限）；导入导出、
预算、统计、分类学习、自定义分类、去重指纹规则、微信与银行解析器、通知白名单均未改。
Manifest 未新增任何权限，未引入新依赖。

## 2026-09-29（二）：支付宝交易句式白名单 / 聚合 / 微信页面 / 日志体系与导出 / 旧待确认重判

对应 6 个 commit（`924fe7c` → `435105b` → `0e6c665` → `b34b0bd` → `9b38a4f` → `2dcd427` → `7202a41`）。
**Room v14 → v15；版本 0.6.0(7) → 0.6.1(8)。**

### 1. 支付宝：已验证交易句式白名单，删掉「无交易证据也进待确认」的宽泛兜底

**根因**：截图样本「你有一笔12.70元的支出，领最高2.7元满5元提现」含三个金额。按整条文本打分时
推广用语让 2.7 与 12.70 打平 → 解析器报「存在多个金额」→ 进待确认，正确金额丢失。

`AlipayRules` 改为**句式白名单**：`你在{商户}有一笔{金额}元的免密/自动扣款支付`（真机样本）与
`你有一笔{金额}元的支出`（截图样本），**金额只取句式内部**；逐字段匹配（title/text/bigText/
textLines/messages 各自独立），**绝不跨字段拼句**；同句多字段重复按金额去重算一笔，
两条句式给出不同金额则保留歧义；条件句/示例/未来扣款/失败语境里的句式判 `NON_COMPLETED_CONTEXT`。

**删掉的兜底**：旧「没有交易动词但有唯一金额 → 待确认」让 `59元/年起` 这类报价变成待补金额的账。
现在**没有交易证据就是 Ignore**，唯一保留的待确认是「有完成态证据但读不出方向」（字段缺失的真交易）。
`Ignore` 带机器可读 `code`：`PROMOTION_FILTERED` / `SUMMARY_FILTERED` / `UNSUPPORTED_TEXT` /
`NON_COMPLETED_CONTEXT`——**未支持文本与已确认广告分码**，59 元那条如实记「未支持」而不是硬说成广告。
`ParseResult` 新增可选 `code`（微信/银行不填）；AlipayParser → **v4**。

### 2. 聚合：子通知与解析器共用同一份交易证据

旧「整条文本必须有唯一金额」的筛选会把带推广金额的真付款在到达解析器之前丢掉。现在命中交易句式
的子通知一律放行；`needsChildren` 同理（摘要自身恰好一笔不展开，多笔/汇总展开，不强行当一笔）。
**三种结局分开记**：`GROUP_SUMMARY_READ_FAILED` / `GROUP_SUMMARY_EMPTY` /
`GROUP_SUMMARY_CHILDREN_FILTERED`，诊断带兄弟数与按原因分类的筛除数。子通知可能晚到 →
**2 × 400ms 有上限重试**（可注入），不轮询；三种无子通知的情形都会让摘要自身再走一遍解析器。

### 3. 微信支付详情页：读取节奏、补字段、待确认补记

- `PageReadGate`：300ms 内重复事件合并、读取不并发；
- 窗口重新确认：空窗口 3×120ms 重试 → `PAGE_EMPTY`；切走微信立即静默停止；抛异常 → `PAGE_READ_FAILED`；
- 提取增强：支付状态 / 显式交易时间 / 显式交易单号 / **无货币符号金额**（`-36.80`，排除单号尾号余额
  日期时间戳与整数，形态唯一才认，符号不当方向）；
- **按页面交易时间对齐**（不是打开时间）：有账单 → 补字段（只补空、尊重用户改过/清空的商户、
  不动已确认分类）；无账单 → 存商户证据等通知认领 + **有标注交易时间才**生成待确认补记
  （页身份 = 单号，否则金额+交易时间，幂等）；没有标注时间不补记；
- 通知后到时 `save()` 收掉同来源同额同交易时间窗口的页面补记（`PENDING_SUPERSEDED`），
  通知自己产生的待确认不受影响 → **三种到达顺序不重复记账**；
- 诊断区分：页面为空 / 读取失败 / 格式未匹配 / 商户不明确 / 账单无从关联，另加
  「不是完成状态」「已生成补记」「证据不完整」。

### 4. 日志体系：四个数字、按过程分组、合并、三档保留（Room v14 → v15）

**根因**：页面渲染 200 行就显示「共 200 条」、复制也只取那 200 条——用列表长度冒充总数。

- **四个数字分开**：数据库 `COUNT(*)` / 筛选范围 / 页面已加载 / **导出实际写出行数**；
  分页 `LIMIT/OFFSET` + 「加载更多」，不调大常量；
- **按一次处理过程分组**：`captureId` 串起通知行与阶段事件，展开看各阶段；同 key 更新顺次记
  `version`；子通知带 `parentId` 挂到摘要；**通知标识 ≠ 交易标识**写进实体与分组注释；
- **合并只合并完全相同内容**：`dedupCount` + 首次/最后时间；不同内容不并（真实付款不被降噪吃掉）；
- **三档保留 + 体积上限**（界面原样显示）：最近 7 天 / 10,000 条 / 页面诊断 500 条 /
  单字段 4,000 字符（`truncated` 打标）；上限可注入以便测试；
- **清理记账**：单行 `debug_log_meta`（写在日志表外面）；旧版本清理数量**永远显示「未知」**；
- **开关说明改为真实行为**：微信未命中关键词只留结构+一条提示；支付宝/银行卡通知与阶段诊断
  **始终保存正文**（否则「这条推送为何被忽略」无从查证）；普通聊天不因此默认保存。

### 5. 「导出日志」文件导出（SAF）

`导出日志 → 选择保存位置 → 保存完成`：`ActivityResultContracts.CreateDocument` + 项目既有
FileProvider authority（**不申请存储权限**）。头部含应用版本、**构建标识（versionCode + 打包时间）**、
解析器版本、开关、导出范围与筛选、导出开始时的总数（数据库口径 + 筛选口径）、快照口径、分组说明；
正文按 `captureId` 分组（组头通知行 → 各阶段）；**尾部「实际导出条数」来自实际写入计数**，
与头部口径不同并各自标注；截断行内联标注「（已截断）」；取消 / 空间不足 / 写入失败分别提示，
失败绝不显示成功，中途取消写「文件不完整」标记。分批 400 条流式写入，**不拼大字符串、不进剪贴板**。
`versionCode 7 → 8`、`versionName 0.6.0 → 0.6.1`——同号两包系统与用户都分不出来。

### 6. 旧待确认「重新识别未处理项」

`PendingRecheck` 只读重判：**只用 `rawNotificationText`**（不看行上旧的 reason/parserId/version，
标题不编造），空原文直接标「无法重新判断」；结果分四组：**可补全为账单 / 识别为应忽略的广告汇总 /
仍然无法判断 / 缺少原文**。识别值只作为确认对话框的**初值**，行上已有金额并排展示且明确写
「识别结果不会自动替换它」；入账与忽略仍逐条确认；重复识别幂等、不回写待确认。
确认路径先查同源同额同时间窗的正式账单：**指纹不同 → 报「已在账单中，未重复入账」并保留待确认**
（那可能是另一笔，替用户删行等于替他做决定）；指纹相同走既有唯一索引收尾。
Room schema 未动。

### 验证

- JVM **560**（0 失败、2 跳过）；instrumentation **93**（0 失败、2 已知跳过）；lint **0 error / 56 warning**
  （与基线同量级）；`assembleDebug` 成功。
- **真实升级**：`bcf3dd7`(v14) APK 装好并播种 2 条日志 + 1 笔账单 → 覆盖装本版 →
  `user_version=15`、老日志与账单保留、`firstSeenAt=createdAt` 回填、`debug_log_meta` 存在、
  进程存活、`AndroidRuntime` 无输出。
- **模拟器界面验收**（`docs/verification/2026-09-29/`）：日志页四计数/保留策略/清理记录/分组；
  导出全流程（对话框 → SAF → 已保存：误解记账_调试日志_2026-09-29.txt，实际导出 6 条 · 3.8 KB）；
  导出文件回读（头部 0.6.1(8)、`解析器版本：bank=1，alipay=4，wechat=2`、尾部 `实际导出条数：6`、
  4 个分组）；待确认页「重新识别」→ 12.70 归可补全、59 元与昨日提醒归可忽略、原卡片仍在；
  设置页两处过期说明已改（`微信、支付宝、银行`）。
- **未验证**：真机上句式命中率、聚合重试窗口、数千条日志的导出、`-36.80` 页面的真实字段形态。

### 未改动

微信/银行解析器、分类链路、预算、统计、导入导出、备份格式（仅 `databaseVersion` 放宽到 10..15）、
自定义分类、Room 其余表。**Manifest 未新增权限，未引入新依赖。**

## 2026-09-29（三）：支付宝句式与商户 / 红包权益 / 支付宝页面读取 / 日志导出大批量验证（交付包 0.6.2(9)）

### 1. 真实付款必须入账（句式内部取金额）

43.00 / 50.95 / 12.70 三条样本走**完整管线 + 真实 Room**：各入一笔，推广金额（领最高2.7元满5元提现）
不参与金额选择；**没有商户不影响交易成立**——商户为空只是少一个字段，不是「等用户补金额」。
真机 3.50 免密样本商户保持不变。旧版「金额前必须有完成态短语」的错误没有回退：
支付宝的「支出」在金额后面，靠句式白名单接住。

### 2. 红包权益不再进待确认

**根因**：`你有淘宝闪购5元红包今晚失效` → `PaymentVerbs` 把「红包」当收入动词 → 方向 INCOME、
金额 5.00 唯一、又没有完成态证据 → 一路走到待确认（金额与方向都被记错）。

**改动**：`AlipayNoise` 新增 `UNCLAIMED_BENEFIT`（原因码 `BENEFIT_FILTERED`）：**权益词 + 没有完成态
证据 = 权益提醒**，既不入账也不进待确认。判据刻意**不是**「今晚失效」这类状态词黑名单——
换个说法（即将过期 / 快去使用 / 恭喜获得）就会漏回来。同时给完成态补上 `已收到 / 已领取 / 已入账`：
真实红包收款是「钱已经进账」，不能因为同一个词被吃掉。判定顺序上权益先于推广（两者词表重叠，
先判权益才能让诊断说出「这是没用的权益」而不是笼统的「这是广告」）。
`59元/年起` / `昨日银行卡有支出` / `点餐用上，还能省一笔` 三条保护样本保持不变。

### 3. 通知里的商户提取

`expense_claim` 句式没有商户位，原来直接 `merchant=null` 返回。现在按证据强弱取：
**句式自带商户 → 同一字段里的显式标签 → 全通知恰好一个标签**；两个及以上标签放弃
（那可能是摘要把另一笔的商户带进来了）。渠道名（支付宝/微信支付）、系统服务名（服务通知）、
包名（含小数点，或标签值被小数点截断成 `com`）一律不算商户。**无证据保持为空**，不按金额猜。

### 4. 同额不同商户不再被吞

`AlipayRules.transactions` 的去重键由 `金额` 改成 `(金额, 商户, 是否被拦)`：
同一句被多个字段重复书写仍然算一笔；**同额不同商户**（或一处是非完成语境、另一处不是）
是两条互相冲突的证据，必须留给上层 —— 上层会把这条通知放进待确认，而不是替用户挑一个。

### 5. 支付宝页面读取（无障碍）

新增 `AlipayPaymentPageExtractor`（付款成功页 + 单笔账单详情页）与共享类型
`PaymentPageEvidence` / `PageTextLines`；微信提取器同步改用共享类型（行为逐字节等价）。
可读金额、方向、状态、商户、实际交易时间、显式交易单号与**无法识别的原因**；
无符号金额只在明确交易详情上下文中认；商品描述里的「收入」不决定方向；
「支付宝 / 余额宝 / 花呗」等支付机构与支付方式**永远不是商户**。

服务侧：`CaptureSource(WECHAT/ALIPAY)` 把包名与「该查哪个监听开关」绑在一起，
**读树前核对当前活动窗口包名**（不拿旧事件读别的应用），空窗口有限重试、切走立即停止；
`android:packageNames` 加入支付宝（无障碍配置层就按包名过滤，不改它事件根本送不到）。
补全链路（补字段 / 存证据 / 生成待确认补记 / 旧页面用页面标注时间）完全复用同一条路径，
**没有另开入账路径**，也没有恢复任何 App 内「增强识别开关」。

### 6. 日志导出大批量验证（发现并修掉 2 个缺陷）

- **extras 被截断却不打标记**：`truncated` 原来只算 title 与解析器正文，而 `extras` 等字段同样入库、
  同样原样导出 → 收件人会把砍掉的内容当成完整原文。改成逐字段收集截断位。
- **写入失败留下的半截文件没有「不完整」声明**：原来只有主动取消才标记；磁盘写满 / 文件描述符失效 /
  协程被取消时文件断在正文中间却不声明。现在失败路径也尽力补写标记（介质彻底坏掉时写不进去，
  属物理限制），并照旧回报失败。

新增 11 条 instrumentation 测试（201 / 301 / 5,000 条、分批边界 400/401、页面只加载一页时导出全表、
导出期间并发写入与保留策略清理、筛选口径、长字段截断、写入失败、中途取消、不选位置），
统一断言「尾部实际条数 = 回读文件里能数出的记录数 = 接口回报的条数，且导出 id 集合与库里集合相等」。
**5,000 条在模拟器上 2.3 秒写完，3,320,849 字节，无漏无重。**

### 7. 版本与交付命名

`versionName 0.6.2` / `versionCode 9`；设置页新增**「关于」卡片**（版本、内部版本、构建时间），
与日志导出头显示同一组标识。新增 `tools/package-apk.ps1`：构建 → **从 APK 本身读版本** →
唯一命名（`误解记账_v0.6.2_9_20260929-221908.apk`）→ 记录 SHA256 并写交付说明；
`dist/` 已加入 `.gitignore`（APK 与交付说明不进版本库）。
脚本**不改版本文件**，版本递增仍由人决定并提交。

### 8. 参考项目对照（只借鉴合适的）

- **SmartLedger**：其句式表里就有 `一笔([\d.]+)元的支出`（它注释里的例子是 42.75），
  与本轮样本同族，算独立佐证；但它的**裸变体**（`42.75元的支出` 无「你有一笔」锚点）
  没有采用——那会让「5元的支出优惠券」这类广告文字命中。它的 `ParseConfidence` 分档与我们同思路。
  它的商户提取也是标签式（`商户：`/`收款方：`），但**按 App 包名给默认商户**（`isShoppingApp`）
  的做法没有采用：那正是需求禁止的「用包名冒充商户」。
- **Seamless**：其 `AlipayTransferExtractor` 主要处理**转账收入**，不等于普通消费详情页；
  只读了它的组织方式，**未复制任何代码、正则或词表**，因此 `THIRD_PARTY_NOTICES.md` 无需新增条目。

### 验证与未验证

见 §6 本节条目；交付包路径与 SHA256 见 §5。**真机页面样本、红包权益的其他写法、
>5,000 条导出仍未验证**，不得写成真机端到端已通过。

---

## 37. 2026-09-30：三个独立缺陷的修复（0.6.2/9 → 0.6.3/10）

起因是一次**独立检查**：上一轮交付后重新复现，发现三个各自独立、且都属「静默出错」的缺陷。
本轮只修这三个，不重做系统；每一条都**先用测试复现，再改，再验完整处理流程**。

### 一、优惠券「已到账」被当成收入

**复现（合成边界用例，**不是**真实通知样本）**

| 输入 | 修改前 | 修改后 |
|---|---|---|
| `已到账5元优惠券，今晚失效` | **Success / INCOME / 5.00**（直接入账） | Ignore（`BENEFIT_FILTERED`），不入账、不进待确认 |
| `你已领取5元红包，今晚失效` | **NeedsReview / INCOME / 5.00** | Ignore（`BENEFIT_FILTERED`） |

**根因**：`到账` / `已领取` / `已收到` 被当成「交易完成」的证据，而**没有人问这些动词的宾语是什么**。
`AlipayNoise.COMPLETED` 里就写着 `已领取`、`已收到`，于是 `isUnclaimedBenefit` 一开头 `hasCompletedTransaction`
返回 true → **整条权益判定被跳过**；`PaymentVerbs` 又把 `红包`、`到账` 当收入动词，方向也就跟着错。
两个样例分别走的是「自由文本闸门放行」与「方向读出来 → 落到 NeedsReview」，但错的是同一个前提。

**改动**（`AlipayNoise.kt` + `AlipayParser.kt`，解析器 `alipay v4 → v5`）

1. 新增 `benefitArrival(text)`：**完成态动词的宾语是不是权益**。在 `到账 / 已领取 / 领取成功 / 已收到 /
   已入账 / 已发放` 前后各留一个小窗口（前 4 后 6 个字符），窗口里出现权益词、**且整条没有资金证据**
   （`余额 / 现金 / 银行卡 / 零钱 / 账户`）时判为**权益到账**。
   - 位置而不是词表全局命中：`红包` 出现在句尾不能替另一句话里的金额作证。
   - 前置定语（`5元代金券已到账`）与后置宾语（`已到账5元优惠券`）两种语序都能覆盖。
2. `isUnclaimedBenefit` 的顺序改成 `benefitArrival` → `hasCompletedTransaction` → `hasBenefitWord`；
   权益词表按同类语义补全（`优惠码 / 兑换券 / 折扣券 / 免单券 / 卡券 / 券包 / 体验券 / 加油券`），
   `会员 / 额度 / 奖品 / 权益卡` 只在**宾语位置**才承认。
3. `AlipayParser` 把权益闸**提到方向判断之后、任何入账之前**：旧顺序里「有完成态 + 有方向」会先一步
   返回 Success，权益判定根本没机会跑。判定复用 `AlipayNoise.classify` 的**同一个函数**，
   单条通知、聚合子通知、旧待确认重判（`PendingRecheck`）因此是同一份规则。
4. **没有全局屏蔽**「到账 / 红包 / 优惠券」：`支付宝到账 ¥50.00`、`你的账户到账 50.00元`、
   `红包到账，余额增加50.00元`、`已收到转账 ¥50.00，入账到银行卡` 仍走正常收款路径。
5. 顺带修掉一处**同源**的漏判：`PaymentVerbs.NOT_A_SIGNAL` 原来会把「收款方」整段剥掉，
   `收到转账`「收款方张三」这类真回执因此判不出方向——`收款方` 是字段标签，不该连动词一起剥。
   （测试 `recordsAnInboundPaymentAsIncomeNotExpense` 覆盖。）

**被修改的旧契约**：`AlipayParserTest.aReceivedRedPacketStillNeedsConfirmationInsteadOfBeingDropped`
原本断言 `你收到一笔5.00元红包，已收到` **不能**被权益规则吃掉。**旧契约是错的**：那条通知的宾语就是
红包本体、且没有任何资金证据，它不是现金收款而是权益提醒。已改名为
`aBenefitWordAttachedToAnArrivalVerbIsStillABenefitNotCash` 并断言 Ignore，同时在测试注释里写明
旧契约为什么错、真实现金收款由哪条测试保护。

### 二、支付宝页面把优惠金额当作实付金额

**复现（合成页面节点，**不是**真机样本）**

```
付款成功 / -43.00 / 商户：铁路售票测试商户 / 优惠 ¥5.00 / 交易时间 2026-09-29 17:47:17
```

| 项 | 修改前 | 修改后 |
|---|---|---|
| `PaymentPageEvidence.amount` | **5.00** | **43.00** |
| `transactionType` | EXPENSE（因为 `¥5.00` 无符号，方向也没了） | EXPENSE（来自 `-43.00` 的负号） |

**根因**：`AlipayPaymentPageExtractor.extract` 先跑 `MoneyParser.scan(整页拼接文本)`，只要「带货币符号的
唯一候选」就直接采用。主金额 `-43.00` 没有货币符号、没进 `MoneyParser` 的强候选路径，而优惠金额带 `¥`——
于是**「有没有货币符号」这个与字段含义无关的特征赢了**。拼接成一句话之后，「哪一行、哪个标签」也没了。

**改动**（`AlipayPaymentPageExtractor.kt`，**只改这一层**；`MoneyParser` 未动，微信 / 银行 / 账单导入不受影响）

1. 金额候选改成**逐行**收集，保留行内位置与所在节点：`AmountToken(lineIndex, start, signed)`。
2. 每个候选带上「字段关系」：`inlineLabel`（同行、紧邻在数值前的标签）/ `parentLabel`
   （独占前一行、值在子节点或下一个兄弟节点上），再映射到 `FieldRole`：
   `ACTUAL_PAYMENT / ORIGINAL_PRICE / DISCOUNT / BALANCE / FEE / NON_MONEY`。
3. 选择顺序：**被指名的实付字段** → **没有任何「这不是本笔金额」标签的候选（唯一）** →
   **只按形态兜底**（带货币符号或带正负号的裸小数，且没被标成优惠 / 原价 / 余额）。
   `优惠 ¥5.00` 在这三档里都被「页面明说它不是本笔金额」挡住。
4. **票数唯一才认**（按绝对值去重，覆盖 `text` 与 `contentDescription` 重复表达同一数字）。
   认不出时给出准确原因：多个候选/字段冲突 → `AMOUNT_AMBIGUOUS`，只有一个带标签的「不是钱」→
   `AMOUNT_NOT_FOUND`，方向定不了 → `DIRECTION_UNKNOWN`。
5. 保留 `BigDecimal` 与符号：`amountFromSignedDecimal` 与方向投票都来自带符号的裸小数；
   `PaymentPageEvidence.amount` 仍是**正数**（符号是方向线索）。商品描述里的「收入」二字不影响方向。
6. 标签的表内顺序按「最具体优先」重排，并修掉一处误判：`应付金额` 里含「付金额」、`原价` 与「优惠」可能
   同时出现——顺序错了会让「应付」被当成实付字段、让冲突消失。`应付金额 / 应收金额` 归入实际支付那一档
   （页面只写「应付」时不能因为名字里有「应付」就认不出金额）。

**下游一起验了**（`MerchantEnrichmentTest`，真实 Room）：页面证据 43.00 参与关联、**改到 43.00 那笔**；
同窗口里另一笔 5.00 账单**一字未动**；没有对应账单时生成的待确认补记金额是 **43.00**，不是 5.00；
`fillMerchant` 的「只补空、不覆盖用户改过或清空过的商户」与「已确认分类不被改写」两条既有测试继续通过。

### 三、日志导出必须使用一致的数据快照

**旧行为**：导出按 `ORDER BY postTime DESC, id DESC` + `LIMIT/OFFSET` 分批重读原表，靠「按 id 去重」兜住
新增行、并把「导出期间清理导致少写」当成正常情况，让用户以尾部数字为准。**这只证明计数自洽，不证明导出完整。**

**新契约（v0.6.3 起）**：在**一个明确的一致性时间点**固定本次筛选范围内的**记录及其内容**，本次导出
完整输出这份快照。

- 快照建立**之后**写入的新日志**不包含**在本次文件内；
- 快照建立**之后**原表的更新、合并、清理**不改变**快照内容；
- 文件头写「快照时间 / 快照记录数（同一事务内取的全库 COUNT(*)）」，文件尾写「快照记录数 / 实际导出条数 /
  导出完成：是」。**成功时头尾两个条数必须一致**；不一致即失败。

**怎么保证一致性**：`DebugLogRepository.snapshot(filter)` 把「筛选计数 + 全库计数 + 分批读取」
全部放在**同一个 `database.withTransaction { … }`** 里。SQLite 事务在第一次读之后持有稳定的读快照，
所以分页边界不会因 OFFSET 平移漏行或重复，事务外发生的一切都进不来。快照大小与筛选计数在同一事务内取，
两者天然一致。生产侧由 `AutoLedgerApp` 注入 `transaction = { database.withTransaction { it() } }`；
仓库层默认实现是「不开事务、直接跑」，好让假 DAO 的单测不必造数据库。

**为什么不用临时表**：临时表要 `CREATE TABLE` / `DROP TABLE` 这类 DDL，还要处理进程被杀留下的过期表。
这条链路的内存峰值本来就被 `MAX_ROWS`(10,000) 与单字段上限压住（与旧实现攒行同量级），
所以选**不落盘的一致读**：没有额外 DDL、没有临时文件、崩溃后没有残留物需要清理——
**「成功 / 失败 / 取消后清理」这件事被设计掉了，而不是靠收尾代码去保证**。

**其余要求**：
- **外部文件写入不在任何数据库事务里**（先建快照、事务结束，再打开用户选的位置）。挑位置、存储慢、
  分享都不会长时间占着数据库。
- 仍走 SAF 保存与系统分享，后台协程 + 流式写入，不拼巨型字符串，**未新增任何存储权限，日志不上传**。
- 建立不了快照（读库失败）→ `Outcome.Failure`「无法建立日志快照」，**不退化成「读到哪算哪」**；
  写出条数与快照条数不符 → 失败 + 尽力补「文件不完整」标记。取消与写失败各自写自己的标记；
  磁盘彻底写不进去时连标记也写不成（物理限制），此时**界面状态**是最后一道防线：
  只有 `Outcome.Success` 才显示「导出成功」，且只有成功才写「导出完成：是」。
- 顺带清掉一处**新契约下才会暴露**的隐患：`groupLogRows` 现在按主键去重。快照来自主键唯一的一张表，
  重复 id 只可能来自调用方拼接错误，那会让「写出条数 = 快照条数」这条契约默默不成立。

**测试改成验证完整快照**（`DebugLogExportFileDbTest`，真实 Room）：
- 在固定时间点取得预期 id 集合**与每行的字段内容**，导出后**回读文件**逐条比对：
  不漏项、不重复、不混入后来的数据、内容也不被后来的修改污染；
- 导出期间**新增**（`afterSnapshotTaken` 与每组之前写入）、**更新**（`recordOutcome` 改阶段 + `bumpDuplicate`）、
  **合并**（同指纹重复投递走仓库真实路径）、**清理**（把保留上限压到 600/800，触发真实 trim）
  以及**整表清空**（过程中按「清空日志」），四种扰动都覆盖；
- **不同位置**的改动与**分页边界**：400 / 401 条正好压在批边界上，头（第 1 条）、边界（第 400 条）、
  末条（第 401 条）同时改动；
- 并发用**可控同步点**（`afterSnapshotTaken` / `beforeGroupWrite`），不依赖碰运气的延时；
- **不再**断言「输出是原集合的子集」「开头与结尾都在的记录没丢」「尾部数量等于实际输出数量」——
  那三条都无法区分「快照完整」与「导出被削短」；
- 保留 201 / 301 / 400·401 / 5,000 条，**补生产上限 10,000 条**。
- 断言辅助函数改成**一次扫完全部记录**再比对：逐条重扫整个文件会把 10,000 条那条变成二次复杂度
  （实测从秒级变成分钟级），而它要证明的东西一个字都没变。

### 保护现有功能

以下输入与流程都有回归（解析器 + 完整管线 + 真实 Room）：
`你有一笔43.00元的支出，点此查看详情。`、`你有一笔50.95元的支出，点此查看详情。`、
`你有一笔12.70元的支出，领最高2.7元满5元提现`、`你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付，点此查看详情。`
`支付宝到账 ¥50.00`；`你有淘宝闪购5元红包今晚失效`、`59元/年起…`、`昨日银行卡有支出，点此去查明细`、
`点餐用上，还能省一笔` 继续 Ignore 且不入库。
聚合通知处理、通知先到 / 页面先到 / 页面重复打开、同金额不同交易不误合并、商户独立显示与编辑、
分类建议与用户确认与学习规则、微信 / 银行 / 账单导入导出 / 备份恢复 / 统计与预算均未改动。
**测试用的是隔离的 in-memory Room 与模拟器**，没有拿真实用户账单做破坏性验证。

### 合成输入 / 模拟器 / 真机分别是什么

| 输入来源 | 覆盖了什么 | 不能证明什么 |
|---|---|---|
| **合成输入回放**（两条权益边界、合成支付宝页面树、三个候选金额等） | 解析规则语义、字段关系判定 | **不是**真实通知或真实页面样本，真机是否推送这种写法未知 |
| **真实 Room（instrumentation，in-memory）** | SQL 侧行为、事务一致性、快照在并发增删改下的完整性 | 不覆盖真实设备上的存储 / SAF 行为 |
| **模拟器验证** | 安装、启动、升级、界面与导出流程 | 不等于 OPPO 真机的通知投递与页面结构 |
| **真机验证** | —— | **本轮没有真机验证**；`samples/` 里没有新的真实样本 |

### 仍未验证（不得写成已通过）

- **支付宝真机页面**：`AlipayPaymentPageExtractor` 的字段标签文案（优惠 / 实付 / 应付 / 余额在真机上
  到底怎么写）、金额是否带 `¥`、标签与值是否分节点，全部只有合成树测试。真机需要的是
  `ACCESSIBILITY_DUMP` 转储出来的第一份真实节点树。
- **权益到账判定的召回面**：`已到账5元优惠券` / `你已领取5元红包` 是合成边界用例；
  真机是否还有别的写法（如「已发放到卡包」「已存入」）没有样本，`BENEFIT_FILTERED` 就是为观察它准备的。
  `到账/领取` 的宾语窗口取「前 4 后 6」，是**合成用例下选定的值**，真机需要样本校准。
- **支付宝 v5 在真机推送上的命中率**：`支付宝到账 ¥50.00` 这类现金收款只有合成测试。
- **10,000 条导出的真机耗时与内存**：已在模拟器上跑到生产上限，但真机存储更慢，
  快照期间行驻留内存的峰值也未在低内存设备上量过。
- **真机上的 SAF 保存与分享**（沿用既有实现，本轮未改）。


---

## 38. 2026-10-03：个人扫码付款漏记、页面读取时机、采集可观测性（0.6.3/10 → 0.6.4/11）

起因是 **2026-10-02 的两份真机调试日志 + 一张付款截图**：一笔 **12.00**、一笔 **0.10** 的
个人扫码付款都没有记账；第二份日志比第一份多出三条页面诊断，最新那条是
「只有『微信支付』和一个 ProgressBar」。截图里的页面完整写着金额与状态，
所以「页面里没有信息」这个解释不成立。本轮按「先复现、再改、再验」处理，不做无关重构。

### 一、先读日志能看到什么，看不到什么

**能看到**（这些是事实）：

- 2026-10-01 17:59:10 之后有 1 条「监听已连接」与一串微信通知回调，
  最后一笔入账是 `已支付¥4.50`（17:59:47）与 `[2条]…已支付¥8.00`（18:01:34）；
- 2026-10-01 20:01:58 之后，直到 10-02 23:26 导出，**没有任何一条来源通知回调**；
- 10-02 当天有 4 条页面转储（16:16:01、23:23:33、23:23:39、23:24:17），说明无障碍服务当时在跑；
- 23:24:17 那次读到的是 `FrameLayout` + `TextView(微信支付)` + `ProgressBar`；
  23:23:39 那次根节点 `FrameLayout` 里全是空文本；23:23:33 那次根节点 `[0,0][1080,2412]` 亦无文本。

**看不到**（**不得**当成已知原因，本轮也没有把它们写成结论）：

- 那两笔付款当时系统到底有没有投递通知、有没有送达应用；
- 通知监听服务当时是否连接、是否在处理之前就出了异常（**没有任何断开事件**，
  而「没有日志」与「没有连接」是两件事）；
- 页面加载完成之后的事件是否被丢弃；
- 无障碍读到的真实节点树里到底有哪些文字（`samples/` 里这一页只有**截图转录**）。

所以本轮把「能不能看见」和「看见了之后能不能认出来」当成两件事分别处理。

### 二、真机页面上「转账」两个字害了这一页

页面逐行文案（隐私字段已替换，原文见 `samples/2026-10-02-wechat-qr-payment-detail.txt`）：

```
-12.00 / 扫二维码付款-给收款人甲 / 当前状态 支付成功 / 收款方备注 二维码收款
支付方式 零钱 / 转账时间 2026年10月02日 21:00:43 / 转账单号 1000…0000
```

`WeChatPaymentResultExtractor` 里有一条 `转账|红包|收钱|已存入零钱` 的正则，
**整页出现「转账」就拒绝**。而这一页上有 `转账时间` 与 `转账单号` 两个**字段标签**——
于是这一页从来就没被认出来过，商户当然也永远补不上。

**改动**：页面类型改为显式判定（`WeChatPageKind`：二维码付款 / 商户支付 / 转账 / 红包 / 退款 / 收款），
只有**支出形态**的两类继续往下走。判据写成 `转账(?!时间|单号|记录|说明|凭证)`——
看「转账」后面跟的是什么词，而不是看到两个字就拒绝。

**顺带修掉一个更严重的**：`退款成功` 就在完成态词表里，而旧代码不区分页面类型，
所以**一页退款会被当成一页已完成的支出**。现在退款 / 收款各自单独挡住。

**收款对象**取自 `扫二维码付款-给收款人甲`（新增的档 0，排在其他商户证据之前）。
真机页面上没有「商户」「收款方」这类字段标签，描述行是唯一的收款对象来源。
同时明确排除：`收款方备注` 的值（`二维码收款`）、支付渠道（`零钱`）、字段标签本身、
页脚（`本服务由财付通提供`）、手机号与包名。

**金额**：`-12.00` 没有货币符号，走 `PageAmounts.bareSigned`（与转账详情页同源，抽成了一份）。
更要紧的是**顺序**：页面上「优惠 ¥2.00」带着 `¥`、主金额 `-12.00` 不带，
旧写法会采用「唯一带货币符号」的那一个 → **把优惠记成本笔金额**。
这与支付宝 43.00 / 5.00 是同一个缺陷在微信侧的形态，所以选择顺序改成
`唯一且未被标成「这不是本笔金额」的货币金额` → `唯一形态的无符号小数` → 放弃。

**方向**：只有支出形态的页面能走到这里，所以方向是支出；负号是**佐证**而不是依据——
「看到任意负数就记一笔支出」在页面类型闸门那一层就被挡住了。

### 三、页面读取：从「一次回调读一次」改成有调度的过程

旧实现在事件回调里直接读一次树，而且 `PageReadGate` **把读取期间到达的事件直接丢掉**。
真机日志正好命中这个形状：先读到加载窗口，正文出现时的事件落在丢弃窗口里，于是永远停在加载态。

**改动**（`EnhancedCaptureService` + `PageReadGate` 重写）：

- `readRequests` 是 `Channel.CONFLATED`：读取期间的多次更新**合并成一条保留下来**，
  读取一结束就取**最新**那一条继续（受闸门限流，不是死循环）；
- `PageReadGate` 变成**限流 + 配额**：同一时刻只允许一个读取，两次至少隔 300ms，
  一阵最多 6 次、总时长 15 秒，超过就明确放弃（`Stop`），窗口过后重新计数；
- **每次读取都重新取根节点、重新核对包名**，绝不持有旧节点反复解析；
- 一次读取的状态分成**七种**（`PageReadState` / `Settled`）：根节点没出现 / 没有可读文字 /
  仍在加载 / 有交易内容 / 普通页面 / 已离开目标应用 / 读取出错。
  前三种做**有界重试**（6 × 400ms ≈ 2.4 秒），跨不过去就按**实际状态**记诊断，
  不再用「窗口节点存在但没有任何可读文本」一句话概括所有情况；
- 进度控件**不再一票否决**：页面上另有地方在转圈（推荐位、刷新按钮）时，
  只要已经有交易内容就正常解析。

新诊断：`PAGE_ROOT_MISSING`、`PAGE_LOADING`、`PAGE_AMOUNT_AMBIGUOUS`，
以及把「有完成态短语但读不出」改成**逐字段**报告（金额是「完全没读到」还是「读到了但不是唯一候选」、
商户是缺失还是冲突），不再写「没有可用的金额或商户」。

### 四、通知链路的可观测性：状态带时间，重绑有上限

**先写状态，再读配置。** 配置来自 DataStore **与 Room 里的恢复设置行**，所以数据库不可用时
连配置都读不出来，而旧实现此时整条链路直接落进 `onFailure`，只留一行 logcat。
现在 `onNotificationPosted` 的第一件事是往**不依赖 Room** 的 `ServiceStatusRepository`
写一条「收到时间 + 来源」，之后无论配置读取 / 提取 / 解析 / 写库哪一步失败，都还答得出
「系统当时有没有把通知交给应用」。

**状态不是布尔值，是带时间的观测**（`ServiceStatus`）：最近一次连接 / 断开 / 来源通知回调 /
页面读取 / 识别或失败，各自带时间。界面与导出头都按「最近一次…是什么时候」表述，
**不断言一个没有时间依据的当前值**；同时明确写着
「没有通知回调**不代表**服务已断开」——这一句是文案的一部分，不是注释。

**有界重绑**（`NotificationRebindPolicy` + `ListenerRebinder`）：两种情况触发——
系统明确回调了 `onListenerDisconnected`；或者打开应用时权限有效、**以前连上过**、
而这个进程里却还没连上。一个时间窗（10 分钟）内最多 3 次，退避 2s / 10s / 60s，
计数**持久化**（进程重启不清零，否则每次被系统拉起都会重来一轮）。
**明确不做**：后台轮询与看门狗；也**不承诺**绕过用户的强制停止或补回强制停止期间错过的通知。

**诊断写入有界**（`DiagnosticSink`）：数据库不可用时，「写诊断失败 → 记一条失败诊断 → 又失败」
是一条真会转起来的递归。现在连续失败 3 次进入 60 秒冷却，冷却期内不再尝试写库，
只把「诊断已暂停」写进不依赖数据库的那一处。

### 五、图片面证据与已有账单的关系（顺带修掉一个静默错账）

旧 `handlePaymentPage` 先判「商户是否读得出来」，读不出就直接往下走生成补记——
**完全不看窗口里是不是已经有这笔账**。于是「一笔已经入账、但页面上读不出商户」的支付，
会被凭空补出一条待确认；用户确认出来就是重复账单。

现在的关系判定抽成 `PaymentPageCorrelator`（纯函数，JVM 可测）：
**金额与方向都相同**才算同一笔；其中还允许补商户的只有「商户为空且用户没动过」的那些；
两笔同额同向都没商户 → 保留冲突，什么都不做。

其余保持不变：有对应账单只补字段；没有则按**页面标注的交易时间**生成待确认补记
（说明里写明「来自微信详情页」）；页身份有单号用单号、没有用金额 + 交易时间，反复打开幂等；
通知后到时**同来源同额同方向同时间窗**才收掉补记（本轮补上方向这一条）。

### 六、导出：合并行的重复次数与首末时间，以及文件头的采集状态

每条记录末尾都有一段统一的观测块：`来源 / 阶段 / 结果与原因 / 重复次数 / 首次发生 / 最后发生 /
是否截断`。相同内容的诊断会被合并成一行，缺了这几个字段，收件人会把一条合并行当成只发生过一次。
旧版本的行没有这两个时间（迁移时为 0），**如实说明**并用入库时间兜底，不编一个时间。

文件头新增「采集状态」块（权限 / 本进程连接 / 各「最近一次」/ 重绑次数），
由界面卡片与导出头**共用同一段文案**（`ServiceStatusText`）——
两处各写一份必然漂移，而漂移的表现是「截图里的状态和文件里的状态不一致」。
列表分页与导出条数无关、尾部计数必须等于快照记录数这两条契约**未变**。

### 七、验证

| 层面 | 结论 |
|---|---|
| 合成页面回放 | `WeChatQrPaymentPageTest` 14 条（改前 9 条失败，含核心那条）、`PageReadClassifierTest` 10 条 |
| 可控时钟调度 | `PageReadGateTest` 6 条，含「读取期间的更新在限流窗口过后仍被读掉」与「总次数有界」 |
| 纯逻辑 | `PaymentPageCorrelatorTest`、`DiagnosticSinkTest`、`NotificationRebindPolicyTest`、`ServiceStatusTextTest` |
| 真实 Room（in-memory） | `PaymentPageCorrelationDbTest` 6 条：补字段 / 不生成虚假补记 / 页身份幂等 / 同额不同时间 / 方向不匹配 |
| 导出格式 | `DebugLogExportFileTest` 新增 5 条；既有 20 条一致性快照用例全部继续通过 |
| 全量 | JVM **658**（0 失败、2 跳过）；instrumentation **126**（0 失败、2 外部样本跳过，Gradle UTP 与 `am instrument` 各跑一遍）；lint **0 error / 56 warning**；`assembleDebug` 成功 |
| 模拟器 | 0.6.3(10) → **交付包** 0.6.4(11) 覆盖安装：`user_version` 仍为 15、账单 / 待确认 / 日志各保留 1 条、进程存活、`AndroidRuntime` 无输出；「关于」显示 0.6.4（内部版本 11）；采集状态卡片正确；设备上走通导出并回读文件（头含采集状态、条含重复次数与首末时间、尾部 1 与快照一致） |

**测试用的都是合成输入与 in-memory 库**，没有拿真实用户账单做破坏性验证。

### 八、仍未验证（不得写成已通过）

- **真实微信页面节点树**：`samples/` 里这一页只有截图转录，节点结构完全未知——
  哪几行在同一个节点、标签与值是否同节点、金额是否只出现在 `contentDescription` 上，
  全部没有样本。所有页面规则仍是**合成树语义**，真机需要的是 `ACCESSIBILITY_DUMP` 的**第一份真实节点树**。
- **10-02 那两笔通知到底有没有到达应用**：本轮只是让这个问题**下次能被回答**
  （文件头的采集状态），并没有回答它。若真机显示完全没有回调，问题在设备端投递，不在解析器。
- **重绑在 ColorOS 上是否有效**：`requestRebind` 只保证「请求已提交」，不保证系统真的重新绑定；
  真机需要看「最近一次连接」是否随之更新。
- **加载窗口的实际时长**：6 × 400ms 是按日志里「先出现进度条、正文后到」推断的有界方案，
  真机上是否够、是否太长，没有样本。
- **真机上的 `收款方备注` 是否总是独立节点**：现在靠词表排除，若真机把它和值放在同一行，
  仍应被排除（有测试），但形态未知。

### 九、真机验收步骤（简短，导出一次就够）

1. 覆盖安装 `dist/误解记账_v0.6.4_11_*.apk`（**不需要卸载、不需要清数据**）；
2. 打开应用一次 → 设置 →「调试与诊断」→ 确认「采集状态」里
   `本进程监听连接` 与 `最近一次连接` 有值（若为「尚未观测到连接」，等几秒再进一次设置页）；
3. **做一笔真实付款**（微信：扫商家码、个人码、转账均可；已有付款记录也可以直接打开它的详情页）；
4. 在微信里打开那笔的**交易详情页**并停留 2–3 秒；
5. 设置 →「查看通知调试日志」→「导出日志」→ 选择保存位置 → 分享回来。

**怎么读结果**（对照文件头与正文）：

| 现象 | 结论 |
|---|---|
| 有 `[通知] …已入账` + 账单页出现这笔 | 漏记已修好 |
| 有 `[通知]` 行但识别结果是「未识别 / 已忽略」 | 看该行的「结果与原因」与阶段诊断，是解析问题 |
| 完全没有来源通知回调，且「最近一次重新绑定」在增长 | 问题在设备端投递，不要继续改解析器 |
| 有 `增强识别：支付详情页仍在加载` 且**没有**节点转储 | 页面在加载窗口就被放弃了，把 `SETTLE_ATTEMPTS × SETTLE_DELAY_MS` 调大 |
| 有 `增强识别：支付详情页格式未识别` + 节点转储 | 把转储发回来，那就是第一份真实节点树 |
| 有 `增强识别：已生成待确认补记` | 打开详情页即可补记，等用户确认；确认前不计入统计 |

**不要**用「反复真实付款」当唯一测试方式：已有付款记录的交易详情页同样能验证补字段与补记两条路径。

### 十、本轮确定解决的代码缺陷 / 仍无法确定的历史原因

**确定解决**：① 页面含「转账时间 / 转账单号」被整页拒绝；② 退款页被当成一笔支出；
③ 读取期间的页面事件被丢弃、加载窗口无重试；④ 已有账单且页面读不出商户时凭空生成待确认补记；
⑤ 通知后到收补记时不看方向；⑥ 配置读取失败只进 logcat；⑦ 数据库不可用时的诊断写入递归；
⑧ 导出的合并行缺重复次数与首末时间；⑨ 无货币符号的金额在转账备用路径读不出来。

**仍无法确定**：10-02 那两笔付款时系统是否投递过通知、监听服务当时是否连接、
页面加载完成后的事件是否被丢弃、真实节点树里有哪些文字。**这四条本轮都没有被证明，
只是下次能被观察到。**

---

## 39. 2026-10-03：微信转账补记闭环与同额交易保护（0.6.4/11 → 0.6.5/12）

### 一、目标与旧版缺口

总目标是“微信转账不能漏记”。0.6.4 已能从转账详情页读金额，但旧服务只有一条用途：
给通知先生成的空金额待确认补金额。若通知没有投递，页面读得再完整也直接退出；因此仍然漏记。

同时审计发现两条会吞交易的关联规则：五分钟内只要同额同向就当作已有账单；通知后到时会把
窗口里所有同额同向页面补记一起删除。连续两笔同额转账正好会命中这两个问题。

### 二、实现

- `WeChatTransferExtractor` 现在同时读金额、显式交易时间、转账对象、转账单号和页面状态，
  并产出统一 `PaymentPageEvidence(transactionType=TRANSFER)`。
- 已有通知待确认：对象一致且候选唯一（没有对象时同样要求唯一）时，完成态详情页把金额、对象和
  真实转账时间写成正式 `TRANSFER` 账单，并在同一事务清掉待确认；未完成页面只补金额并继续待确认。
  通知没有对象名而页面有对象名时，允许唯一匿名通知被页面补全；多候选不再挑最近一笔，明确属于
  其他对象的通知也绝不作为回退。
- 没有通知待确认：只有完成态、金额和页面交易时间齐全时才生成页面待确认补记；失败 / 待接收
  页面不会独立造账。反复打开同一单号保持幂等。
- 页面与正式账单的关联收紧为“一分钟内同额同向且候选唯一”。五分钟只用于候选查询；
  两分钟内另一笔同额转账不再阻止当前页面生成补记。
- 通知后到只收掉唯一页面补记；多条同额补记并存时全部保留，避免删掉另一笔真实转账。
- 待确认确认前的重复检查增加方向并要求候选唯一；同额支出不会阻止确认一笔转账。
- 退款页使用完成事实短语判定；“申请退款 / 扫码退款”等正常付款页服务说明不再整页拦截。
- 页面解析器版本升为 2；应用版本升为 0.6.5（12），Room 仍为 v15，无迁移。

### 三、验证与交付

- JVM：671 项，0 失败，2 个外部样本跳过。
- Android 14 专用模拟器：126 项 instrumentation，0 失败，2 个外部样本跳过。
- lintDebug、assembleDebug：成功。
- APK：`dist/误解记账_v0.6.5_12_20261003-121404.apk`
- 大小：19,794,260 字节。
- SHA256：`D677CE1076A0069398BD8219EFCB33A5F7A04A156316E4441F9AEAA722FB304E`

### 四、仍待真机验证

合成文本树证明规则与下游数据流程成立，不能证明微信真实页面一定向系统暴露相同节点。
真机应覆盖：① `[转账] 已被接收` 通知先到后打开详情，唯一对应时应直接出现正式转账账单；
② 完全没有通知时直接打开完整转账详情，应进入待确认；③ 两笔相邻同额转账，不应互相吞掉；
④ 失败或待接收转账，不应生成正式账单。正式账单和用户确认后的页面补记都应为 `TRANSFER`，
继续遵循“转账不计收支”的现有统计口径。

---

## 40. 2026-10-07：GitHub 公开发布前的密钥与隐私审计

### 一、审计结论

- 扫描当前受版本控制内容及全部本地 Git 历史，未发现 API Key、访问令牌、私钥、Android
  签名密码、keystore、服务账号文件或带用户名密码的 URL；项目当前也没有云端 API 依赖，
  `AndroidManifest.xml` 不申请网络权限。
- `local.properties` 只保存本机 Android SDK 路径，始终处于忽略状态；仓库没有远程地址。
- 发现并处理一处真实隐私残留：`samples/2026-10-02-wechat-qr-payment-detail.txt` 的正文已经使用
  占位名，但脱敏说明仍写出了原姓名。现已改为只说明“原值未保留”，测试正文、金额、时间与字段结构不变。
- 三份真机导出的通知调试日志可能包含通知正文、交易标识或账户信息，且不参与构建和测试，
  已从公开内容删除并加入忽略规则。`docs/verification/reference-01.png` 的 EXIF 与文本注释块已清除，
  像素内容不变并完成实际打开检查。

### 二、长期防护

- `.gitignore` 新增 `.env`、keystore、私钥、服务账号、签名配置与真机导出日志规则；
  `.env.example` 仍允许作为无真实值的配置模板提交。
- 新增 `tools/scan-secrets.ps1`，只扫描 Git 跟踪的文本文件，可用 `-IncludeHistory` 覆盖全部提交；
  命中时只输出规则名与位置，不打印秘密值。
- 新增 GitHub Actions 工作流 `.github/workflows/secret-scan.yml`，每次 push 与 pull request 都扫描
  当前内容和完整历史；`SECURITY.md` 说明私密报告、GitHub Secrets 与测试资料脱敏要求。
- 原开发仓库的旧提交曾包含上述姓名和导出日志。为避免上传旧对象，不直接推送该仓库历史；
  对外发布使用从已脱敏 HEAD 导出的独立单提交仓库 `D:\autoledger-public`，不把原开发仓库历史推到远端。

### 三、验证与影响

- 本地密钥扫描（当前内容 + 全历史）：通过，0 个凭据形态命中。
- `testDebugUnitTest` 与 `assembleDebug`：通过。
- 常见个人标识扫描只命中明确测试占位值、`test@example.com` 和 GitHub noreply 作者邮箱；
  已知真实姓名在当前树中为 0。旧私有历史中仍有 3 个提交包含该姓名，因此它只能留在本机，不能推送。
- 本轮只改发布材料、样本说明、忽略规则和扫描工具，没有修改 App 源码、数据库或依赖；
  当前 APK、版本号与第 5～6 节的功能验证结论保持不变，不需要重新出包。

---

## 41. 2026-10-07：GitHub 仓库首页与 v0.6.5 公开测试 Release 准备

- 仓库根目录新增 `README.md`，说明产品定位、功能、隐私边界、权限用途、安装入口、构建方法和已知限制。
- GitHub Release 的安装包继续放在 Assets，不把 APK 提交进源码历史。准备好的发布正文位于
  `dist/GitHub-Release-v0.6.5.md`，待上传文件为
  `dist/误解记账_v0.6.5_12_20261003-121404.apk`。
- `apksigner verify --print-certs` 确认该 APK 使用 `CN=Android Debug` 证书；因此 v0.6.5 应标记为
  **Pre-release / 公开测试版**，不能宣传成正式签名包。将来切换正式签名时，测试者可能需要先备份、卸载再安装。
- APK SHA-256 复核为
  `D677CE1076A0069398BD8219EFCB33A5F7A04A156316E4441F9AEAA722FB304E`，与第 39 节一致。
- 本机未安装 GitHub CLI，公开仓库也尚未配置 remote；实际上传需先在 GitHub 创建空仓库，或安装并登录 `gh`。

## 公开发布更新：0.6.9（2026-10-18）

本次公开源码同步至 0.6.9 / versionCode 16，Room v15。包含支付宝无标签完成/确认页商户模板、实付定位、订单元数据补充已有支出、按身份与时间补全、空商户留白及诊断范围调整。安装包从 GitHub Releases 下载，不放入源码仓库。

JVM 718 项（0 失败、2 跳过）；capture instrumentation 31 项（0 失败）；lint 0 error / 56 warning。公开说明见 README 与 docs/releases/v0.6.9.md。支持范围明确排除 HarmonyOS 4.0 及以上。APK 沿用 Debug 证书；版本名称不等于生产签名类型。原始真机日志、第三方 APK、反编译证据和本机配置不随源码同步。
