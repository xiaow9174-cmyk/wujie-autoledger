# Codex 研究日志

> **2026-09-28 政策更新**：本日志中「默认候选 A（思想独立实现）」等分级默认值是研究当时的历史决策记录，保持原样；该默认原则已废止，现行开源复用政策见 `PROJECT_CONTEXT.md` 第 1 节。A/B/C 分级体系继续沿用（B = 保留原版权与许可文本的直接复用）。

## 2026-09-23 18:57 — 研究启动与边界

### 当前研究主题
确认目录、AutoLedger 基线和写入范围。
### 已读取文件
D:\autoledger\AGENTS.md；D:\autoledger\PROJECT_CONTEXT.md（全篇接续本会话阅读，当前第 23 节）；用户附件 pasted-text.txt。
### 已确认事实
参考根目录的实际子目录是 SmartLedger-master 与 seamless-bookkeeping-main。docs/research 原先不存在，没有其他 Agent 日志。AutoLedger 当前工作区包含上轮 0.2.1 诊断版未提交改动，HEAD 不能代表全部现状。
### 证据
PROJECT_CONTEXT.md 第 23 节；git status --short；目录实查。
### 当前判断
只读研究；仅写 docs/research；不按默认阶段规则修改 PROJECT_CONTEXT。知识产权分类暂未判定，默认候选 A（思想独立实现）。
### 尚未确认
两个参考项目的许可证、实现与运行可靠性。
### 下一步准确动作
读取两个根 LICENSE、README；搜索 NOTICE/COPYING/文件头；随后定位 AndroidManifest 和通知服务。

## 2026-09-23 授权核查完成
- 实际读取：两个参考目录的根 LICENSE、README；根目录授权文件检索。
- 事实：SmartLedger 为 MIT，Copyright (c) 2026 SmartLedger；Seamless 为 MIT，Copyright (c) 2026 Dyki。文本允许使用、复制、修改、合并、发布、分发、再许可和销售；复制或实质部分须保留版权及许可声明，附无担保条款。未见独立 NOTICE，也没有单列的明确专利授权条款；不能据此担保所有依赖和素材权利。
- 判断：设计思想独立实现记 A；直接复制/改编代码记 B，保留原版权和 MIT 文本；权限越界、来源不清素材或未核查依赖记 C，暂不采用。A/B/C 是本报告的采用分级，不是许可证名称。
- 未确认：依赖逐项许可证、图标/截图等素材权属；本轮不做发布法律审计。
- 下一动作：阅读通知服务、Manifest、解析器、聚合与去重的实际实现。

## 2026-09-23 聚合模块初步证据（继续研究中）
- 文件：SmartLedger service/PaymentNotificationListener.kt。
- enrichPaymentTextFromGroup：activeNotifications，同包、排除同 key、排除 FLAG_GROUP_SUMMARY，按 postTime 降序；优先 groupKey 或 notification.group 相同，再同包时间差绝对值 <=300000ms；只返回首个 looksLikeLedgerChild。
- onNotificationPosted：仅 looksGrouped 且没有支付金额/银行流水信号时补全；摘要有金额则可直接解析；不是恢复全部 N 条，也没有本模块内延迟重试。ticker 用于候选判定，但返回内容仅在 title/content 为空时使用 ticker，有信息丢失风险。
- 判断：同组子通知查询思想 A；直接复用需 B；同包五分钟宽回退不建议照搬。待核查去重是否补救摘要/子通知双处理。

## 2026-09-23 通知、解析、聚合与去重模块完成
- 已读：两方 Manifest、PaymentNotificationListener(Service)、NotificationParser、Smart DedupHelper / PendingConfirmStore、Seamless TransactionRepository；DAO/实体结构定位。
- 证据：Smart NotificationParser.parse 705 行起、normalizeNotificationText 469、looksLikeGroupedSummary 427；先 normalize 再检测 grouped 会去掉典型 [N条] 前缀，若没有 FLAG_GROUP_SUMMARY，纯文本聚合可能不触发补全。此为静态路径推断，未真机复现。同组无时间限制、回退五分钟、选一条、无缓存/延迟/历史恢复。子通知 key 未随补全传入 ParsedPayment。
- Smart parse 输出 ParsedPayment?，Double，HIGH/UNCERTAIN+reason+120字符片段；notificationKey 是包+当前墙钟10秒桶+金额+类型，并非 sbn.key。Seamless parse 输出 Room TransactionEntity?，白名单微信/支付宝，只读 title/text；任何带金额的文本都可能默认 EXPENSE；Double*100.toLong 存分仍有精度风险。
- Smart DedupHelper.findDuplicate 查询过去120秒、同金额分值+type；同商户120秒，同渠道且双方无商户10秒，其余60秒，即使商户不同仍可能60秒合并；无原始事件唯一约束、查再插非原子。Seamless insertIfNotDuplicate 查询时间±60秒同source+amount，不比type/merchant/key；BANK_SMS 与 WECHAT 不同source，不能覆盖微信+银行短信跨渠道去重。
- PendingConfirmStore 使用 ConcurrentHashMap，最多20条、进程丢失；确认前不入正式账的思想可借鉴，但须持久化。
- 判断：设计思路 A，复制 B；窗口静默吞账/默认支出/Double 路径不采纳（C）。AutoLedger 严格指纹仍需保留，后续相似交易仅做候选复核。
- 未确认：实际设备分组结构/乱序、支付文本多字段差异、并发竞态实测。源码支持不等于真机验收。
- 下一步：完成后台生命周期、分类学习、数据模型、导入与隐私核查。

## 2026-09-23 分类与后台初步证据
- Smart SmartCategorizer.categorize：用户商户覆盖 > 商户/备注关键词 > 专属支付方式提示 > 其他；saveMerchantCategory 写 SharedPreferences。Seamless CategoryClassifier.classify 为静态首命中，无学习。两方无分类来源/确认状态字段。
- Smart ListenerStatus：权限与进程内 binder 状态分开，收到通知纠正假断开；requestRebind、forceReconnect(组件切换+Thread.sleep)、15分钟WorkManager、25分钟Alarm、KeepAlive 构成多重恢复。注释声称覆盖更新必撤销权限不能当作平台事实。
- Seamless NotificationListenerHelper 仅查授权；KeepAliveService 默认选开，dataSync 占位服务，并不证明 listener 连接。平台适用性需官方文档核对。

## 2026-09-23 后台、分类、Room、商户与导入模块完成
- 读取：Smart KeepAliveService / ListenerStatus / ListenerWatchdog / ListenerRebindScheduler / SmartCategorizer / HomeViewModel / ConfirmPaymentActivity / Transaction / AppDatabase / CsvImporter / CsvExporter / BackupStorage；Seamless KeepAliveService / NotificationListenerHelper / CategoryClassifier / TransactionEntity / TransactionDao / DatabaseModule / TransactionViewModel / SettingsScreen。
- Smart 学习入口 HomeViewModel.updateTransactionCategory 自动保存非空商户映射，非显式勾选；普通 updateTransaction 不学习。无独立学习规则查看/删除界面。商户覆盖未按收支类型校验，关键词按列表首命中。AutoLedger 已有显式学习、规则查看删除、推测与确认隔离，不应倒退。
- 两方均只建 income/expense 模型，退款变收入、转账未独立核算，无原交易链接；Smart merchant 可由正文提取，也会以京东/淘宝/退款/工资等占位，不能说微信缺失商户已被恢复。Seamless 通知正则、短信银行卡账户、无障碍节点、手填是不同来源。
- Smart DB v1，Double、非唯一 notificationKey 索引、类别外键 SET_NULL；Seamless v1，Long分但解析/手填先Double，无时间/事件唯一索引，fallbackToDestructiveMigration。AutoLedger v4、BigDecimal文本、指纹唯一、正式迁移，应保留优势。
- Smart CsvImporter 是自身9列CSV恢复，不是微信/支付宝官方账单适配；导出有引号转义但导入逐行解析会丢双引号/跨行，日期错误用当前时间，逐行异常静默忽略，恢复不带分类规则/预算/完整通知身份。无对账。Seamless 未发现导入/导出/对账实现。
- Smart 25分钟Alarm+15分钟WorkManager+12秒断连轮询+组件切换属于较重方案；当前OPPO故障没有证据证明需整套移植。Seamless仅用户选开前台与静态ROM指南，无回调连接态/重连/boot receiver。华为指南不等于HarmonyOS适配测试。
- 分类/监听状态/SAF导入思想 A；源码摘用 B；金额浮点、破坏性迁移、内存待确认、静默错误吞并为 C。
- 下一步：隐私和代码质量/统计交叉核查，建立完整矩阵，再整合27章报告。

## 2026-09-23 隐私及平台核查阶段
- Smart manifest INTERNET + overlay + SMS + battery + install + specialUse + boot，allowBackup=true 未见排除规则；UpdateChecker 执行 GitHub Releases 查询和 APK 下载，未发现账单上传/分析SDK，但不能说完全离线。通知/SMS内容有未按DEBUG门控的Log.d。
- Seamless 无 INTERNET；backup_rules/data_extraction_rules排除账单库、WAL/SHM、DataStore，含设备迁移；DEBUG记录通知/SMS及无障碍树。无障碍仅两包、读节点，未发现模拟点击；仍越出AutoLedger仅NLS边界，不采用。
- Seamless SmsBroadcastReceiver 合并PDU但协程无goAsync；Smart有goAsync/finally.finish但逐片解析。两方规则与宣传覆盖率未由业务测试证实。
- 官方文档补核（仅Android平台，不搜索其他竞品）：NotificationListenerService API、Notification Group、FGS timeouts。Android15且target35的dataSync后台运行有24小时累计6小时限制；Seamless占位常驻不能宣称无限保活。原文URL将保留在报告。


## 2026-09-23 统计 / 预算 / 搜索 / AutoLedger 对照完成
- SmartLedger `StatisticsViewModel.kt`：用 `_timeRange.flatMapLatest` 支持 day/week/month/year 四周期；支出分类聚合、交易列表、收入/支出总额均来自 DAO。金额仍是 `Double`，SQL 直接 `SUM(amount)`，不适合 AutoLedger 的金额精度约束。
- SmartLedger `BudgetViewModel.kt` + `BudgetRepository.kt`：预算独立 Room 实体，按 `yearMonth` 持久化，可保存总收入目标与总支出上限；Repository 有分类预算 CRUD，但当前 ViewModel 只处理总预算。
- SmartLedger `SearchViewModel.kt`：关键词只搜索 merchant 或 note；对 AutoLedger 当前微信商户常为空的记录帮助有限。未来搜索应覆盖原始通知、分类、金额或导入后的商户。
- SmartLedger `RecordViewModel.kt`：手动记账直接用 `Double` 金额；但“自动记账之外保留手工补账入口”可借鉴【A】。
- Seamless `StatsViewModel.kt`：按 EXPENSE/INCOME 切换，分类金额、笔数、占比和逐日柱状图均用 `amountCents: Long` 聚合；统计表达更丰富，但底层解析和手动录入仍有 `Double*100.toLong()` 风险。
- Seamless `BudgetViewModel.kt` + `BudgetPreferences.kt`：月总预算与分类预算保存在 DataStore，收入类分类不设预算；预算输入仍通过 `(yuan * 100).toLong()`，存在浮点截断风险。DataStore 思路可借鉴，转换实现不可照搬。
- Seamless `TransactionViewModel.kt`：筛选只影响列表，不影响月度汇总，与 AutoLedger 当前原则一致；手动记账再次使用 Double。
- AutoLedger `StatsSummary.kt` 全程 BigDecimal，并把“用户逐笔确认”与“待确认/未分类”分开统计；两参考项目没有等价语义，这是 AutoLedger 应保留的优势。
- AutoLedger `TransactionClassifier.kt`：用户规则和内置启发式均返回未确认 Suggestion，不把推测当事实；比两参考项目稳健。
- AutoLedger `AppDatabase.kt`：v1→v4 明确迁移、BigDecimal TypeConverter、fingerprint 唯一索引；相比参考项目的 v1 schema 与 Seamless 的破坏性迁移策略，正式迁移可靠性更强。
- AutoLedger 0.2.1 `NotificationProcessor.kt` 已把原文日志和记账分别保护，失败时写诊断事件；参考项目没有同等程度的失败分层日志。
- 代码质量：SmartLedger 功能覆盖广但聚合、去重、金额、日志隐私和 Manifest/源码一致性风险较多；Seamless 分层清楚但 Parser 默认支出、Double 转分、粗去重、破坏性迁移不宜照搬；AutoLedger 功能较少，但精度、确认语义、迁移与诊断保护更可靠。
- 知识产权：上述能力默认【A】独立实现；直接抽取 MIT 代码才转【B】并保留原版权与许可文本。
- 下一步：建立完整功能矩阵、整理至少 15 个具体借鉴点、两项目功能清单、创新分析与版本路线，生成最终研究报告。

## 2026-09-23 最终整合完成
- 已生成最终报告：`docs/research/SmartLedger与Seamless参考研究.md`。
- 报告包含 27 个要求章节、三项目功能矩阵、三条自动记账链路、`[N条]` 专项、Parser/去重/分类/待确认/后台/商户/收支类型/官方账单对账/Room/隐私/代码质量比较。
- 已整理 20 个具体代码借鉴点，并给出来源文件/函数、AutoLedger 当前状态、A/B/C、优先级、难度和真机样本依赖。
- 已整理 SmartLedger 与 Seamless 各 10 项值得借鉴能力，以及 14 项明确不建议照搬的设计。
- 已完成 8 个差异化创新方向和 AutoLedger 0.3～0.7 路线。
- 最终结论保持：当前 OPPO Reno 10 “listener 已连接但没有微信回调”仍未解决；在真机根因明确前，不建议大规模重构或直接搬 SmartLedger 的重保活。
- 本轮只写 `docs/research/`，未修改 AutoLedger 源码、Gradle、数据库、测试或参考项目，未提交 Git。
