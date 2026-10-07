# 支付宝自动记账三方对比审阅（误解记账 / SmartLedger / Seamless）

> 日期：2026-09-28。
> 性质：**只审阅，不改业务代码。** 本轮零代码改动，产出即本文档与开发日志条目。
> 基准真实样本（唯一一条支付宝真机通知，尚未入库 `samples/`，见 §6 Phase 1）：
> `你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付，点此查看详情。`
> （误解记账当前行为：amount=3.50、source=com.eg.android.AlipayGphone、方向=支出，进入待确认。）
> 对象（源码均在本地，行号以本轮阅读时为准）：
> - 误解记账：`app/src/main/java/com/autoledger/…`
> - SmartLedger：`docs/reference-source/SmartLedger-master/…`（MIT，© 2026 SmartLedger）
> - Seamless：`docs/reference-source/seamless-bookkeeping-main/…`（MIT，© 2026 Dyki）

---

## 0. 结论摘要

三套实现最大的差异是**对「识别不了」的处理哲学**：误解记账把识别不了的东西变成**带原因的数据**（待确认表），SmartLedger 把它变成 `null` 丢掉，Seamless 根本没有「识别不了」这个概念（金额+方向词就入账）。这条哲学差异贯穿全部十三层。

对 ¥3.50 真实样本：**误解记账进待确认（差最后一步完成态判定），SmartLedger 静默丢弃（连待确认都没有），Seamless 自动入账但商户为空、无任何确认**。三方都没有正确解决这个模板——修复方案见 §6 Phase 1，且必须以真实样本为锚，不猜格式。

---

## 1. 许可证核验（先于一切结论）

| 项目 | 本地文件 | 核验结果 |
|---|---|---|
| SmartLedger | `docs/reference-source/SmartLedger-master/LICENSE` | **MIT**，`Copyright (c) 2026 SmartLedger` |
| Seamless | `docs/reference-source/seamless-bookkeeping-main/LICENSE` | **MIT**，`Copyright (c) 2026 Dyki` |

- 两个目录均在 `.gitignore`（第 15 行 `/docs/reference-source/`），源码未入库，各自 LICENSE 原样保留。
- 结论：两项目均为 MIT，**允许把具体实现列为「可移植候选」**（本文 §5 即按此标注）。本轮未复制任何代码。
- 未来实际移植时（按 `PROJECT_CONTEXT.md` 第 1 节开源复用政策）：保留原 LICENSE 全文与版权行；在 `THIRD_PARTY_NOTICES.md` 记录来源仓库、许可证、所移植模块、是否修改；禁止改名/改结构规避许可证。至少保留：`Copyright (c) 2026 SmartLedger` / `Copyright (c) 2026 Dyki` 两行随所移植文件或汇总声明存续。

---

## 2. ¥3.50 真实样本的三方行为推演（逐步走代码）

样本文本：`你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付，点此查看详情。`

### 2.1 误解记账——进入待确认，根因明确

链路：`NotificationExtractor` → `NotificationNormalizer` → `ParserRegistry` → `AlipayParser` → `TransactionRepository.savePending`。

1. **方向**（`PaymentVerbs.detect`，PaymentVerbs.kt:55-67）：`NOT_A_SIGNAL` 剥「支付宝|收款方|…」（文本中无这些字面量），`EXPENSE` 词表含「扣款」（PaymentVerbs.kt:33）→ 命中，收入词零命中 → `Signal.EXPENSE`。**过闸。**
2. **金额**（`MoneyParser.scan`，MoneyParser.kt:124-136）：「3.50元」被 `YUAN` 正则命中（MoneyParser.kt:73）；前窗 12 字符「…有限公司有一笔」无 STRONG/WEAK 词，后窗 8 字符「的免密/自动扣款」含 WEAK「扣款」（MoneyParser.kt:82-85）→ 得分 40+60=100 ≥ MIN_SCORE，唯一候选 → `Scan.Unique`。**过闸，金额 3.50 正确。**
3. **动词邻接**（`PaymentVerbs.hasTransactionVerb(["扣款","元"])`，PaymentVerbs.kt:81-91）：「扣款」∈ EXPENSE → true。**过闸。**
4. **完成态界定**（`TransactionPatterns.completionBound`，TransactionPatterns.kt:38-41）：取金额**前 24 字符**「你在湖南云数信息科技有限公司有一笔」（TransactionPatterns.kt:31），在 `COMPLETION` 表（TransactionPatterns.kt:24-29）里逐词找——「扣款」「支付」都在表里，**但它们出现在金额后面**，前窗内一个都没有 → **false。卡死在这一步。**
5. 结果（AlipayParser.kt:68-78）：`ParseResult.NeedsReview`，reason 走 `explain()` 最后一支（AlipayParser.kt:95-96）：**「金额前面没有完成态交易短语，无法确认这是一笔已完成交易」**；金额 3.50 照带（AlipayParser.kt:73，让用户确认时少填一次）、方向=支出、merchant=null（`TransactionPatterns.merchant` 只认显式标签，TransactionPatterns.kt:57-59，样本里没有）→ `savePending` 落待确认表。

**根因一句话：`completionBound` 只在金额前面找完成态短语，而支付宝免密/自动扣款模板的完成词（「…的免密/自动扣款支付」）在金额后面。** 三道闸本身都工作正常，是模板方向假设错了。

### 2.2 SmartLedger——静默丢弃（连待确认都不产生）

链路：`PaymentNotificationListener.onNotificationPosted` → `NotificationParser.parse`。

1. 包名 `com.eg.android.AlipayGphone` ∈ 监控表（PaymentNotificationListener.kt:25）。
2. `isPromotionalOrNonPayment`（NotificationParser.kt:371-400）：噪声表里有「**点击查看**」（NotificationParser.kt:378）——真实模板是「点**此**查看详情」，一字之差没命中（纯运气；若支付宝改版成「点击查看」整类通知会被当营销）。强信号/动账信号均 false → 继续走噪声匹配 → 无命中 → 不拦。
3. `isStrictChatPayApp`（NotificationParser.kt:303-308）对 AlipayGphone 返回 true → 强制 `hasStrongPaymentSignal`（NotificationParser.kt:314-365）：「已支付/付款成功/成功付款/已付款/付款￥/支付￥/一笔N元的支出/收款￥…」全不命中；支付宝分支（NotificationParser.kt:342-349）要求文本含「**支付宝**」字样且配「付款/的支出/的收入/退款」——样本文本里**没有「支付宝」三个字** → **false**。
4. Listener.kt:240-243：chatPay 且无强信号 → `return`。**在 release 构建里什么都不发生：不入账、不进待确认、无日志。** 调试模式也只有一个 Toast「未能识别」。
5. 即使绕过这道闸，`alipayExpensePatterns`（NotificationParser.kt:85-97）也匹配不上：`扣款([\d.]+)元` 要求「扣款」紧跟数字（样本是「扣款支付」）；`一笔([\d.]+)元的支出` 要求「元的支出」（样本是「元的免密」）；全文无 `￥`。**双重失败。**

### 2.3 Seamless——自动入账（商户丢失、无确认）

链路：`PaymentNotificationListenerService.onNotificationPosted` → `NotificationParser.parse` → `TransactionRepository.insertIfNotDuplicate`。

1. 只读 `android.title` + `android.text` 两个 extras 字段（PaymentNotificationListenerService.kt:44-45）——本样本正文在 `android.text` 里，恰好读得到。
2. 金额（NotificationParser.kt:123-131）：无 `￥`；`([0-9.]+)元` 第一个命中 → **3.50** ✓（碰巧唯一；该函数取**第一个**命中，无排除、无评分，「满100元减20元」会取 100）。
3. 方向（NotificationParser.kt:100-105）：收入词表不含样本词；支出词表含裸「**扣款**」（NotificationParser.kt:46）→ `EXPENSE`。
4. 商户（NotificationParser.kt:133-144）：7 个模式全不命中（无「向X付款」「来自X」等，也无 `￥`）→ **空字符串**。「湖南云数信息科技有限公司」就在文本里（「你在{X}有一笔」），没有任何一家的提取器能拿到它。
5. 分类：`CategoryClassifier.classify(merchant, full)` 关键词不命中 → 默认 OTHER（CategoryClassifier.kt:82-83）。
6. **直接落库**（PaymentNotificationListenerService.kt:62-71）：`insertIfNotDuplicate`（TransactionRepository.kt:32-43，±60 秒同来源同金额即丢）→ 入账为支出 ¥3.50，商户空、分类 OTHER、note 塞进原文前 80 字。**无完成态闸门**：「您有一笔50元的账单即将扣款」同样会入账（未来时假阳性）。

### 2.4 小结

| | 误解记账 | SmartLedger | Seamless |
|---|---|---|---|
| 结果 | 待确认（金额/方向已带出） | **静默丢弃** | 自动入账（商户空、无确认） |
| 错误类型 | 保守半步（可见、可一键确认，不产生错账） | **漏账且不可见** | 能记上，但对「即将扣款」类会记错账 |
| 根因 | 完成态只看金额**前** 24 字符 | 强信号闸 + 模板正则双重不匹配 | 根本没有完成态概念 |

---

## 3. 逐层对比

> 每层格式：三方做法 → 优缺点 → **建议**（保留现状 / 参考思路 / 局部移植 / 修改后移植 / 不建议采用）。

### 3.1 Notification Capture（监听接入面）

- **误解记账**：`WeChatNotificationListenerService` 零业务规则；包名集合从 `ParserRegistry.supportedPackages()` 派生（WeChatNotificationListenerService.kt:108-119），未注册来源在**读取内容之前**丢弃；三渠道各自开关，支付宝默认开（AppSettingsRepository.kt:24,71）。
- **SmartLedger**：监听器内硬编码 10 个支付 App + 22 个银行包名 + `contains` 模糊匹配（PaymentNotificationListener.kt:23-67）；关键词表在 Listener（:70-80）与 Parser（NotificationParser.kt:40-52）**各存一份**，靠人肉同步。
- **Seamless**：不过滤包名，所有 App 的通知标题/正文都读进来再在 parse 里丢弃（NotificationParser.kt:72-76）——隐私面最大。
- 优缺点：误解记账「单一事实来源 + 读取前丢弃」最干净；SmartLedger 的模糊银行包名匹配覆盖面广但有第二份列表漂移风险；Seamless 结构最简单代价最大。
- **建议：保留现状。**

### 3.2 notification extras 提取

- **误解记账**：`NotificationExtractor` 提取 title/text/subText/bigText/summaryText/infoText/template/textLines/ticker/MessagingStyle + 全量 extras 快照（40 键×300 字符，仅调试），逐键异常隔离，MessagingStyle 内层键 `text`/`android.text` 双试（NotificationExtractor.kt:23-45, 89-108）。
- **SmartLedger**：标题两级回退 + 正文 6 路包含合并 + ticker 追加（PaymentNotificationListener.kt:415-477），覆盖面接近；Messages 只试 `"text"` 一个键且无逐元素异常隔离。
- **Seamless**：只有 `android.title` + `android.text`（PaymentNotificationListenerService.kt:44-45）。bigText/textLines/ticker 全丢——很多机型上金额恰恰在 bigText。
- **建议：保留现状**（误解记账最全且最防御）。

### 3.3 grouped notification（聚合通知）

- **误解记账**：`GroupedNotificationResolver`——摘要正文**读不出唯一金额**才展开（GroupedNotificationResolver.kt:41-44）；子通知**只认 groupKey 相同、绝无时间回退**（:63-64）；**遍历全部**（上限 20）逐条独立走完整解析（:52-72）；摘要自带金额则直接解析不展开。
- **SmartLedger**：同组子通知里**第一条命中就 return**（PaymentNotificationListener.kt:508-530）——`[N条]` 真聚合 N 笔最多记 1 笔；同组失败还回退「同包 5 分钟内任意像账务的子通知」（:538-542）——会把别的交易的金额安到摘要上。
- **Seamless**：完全不处理聚合。
- **建议：保留现状**（两条硬约束——不时间回退、遍历全部——正是从 SmartLedger 的教训里提炼的，现有研究文档已论证，本轮代码复核确认无误）。

### 3.4 Alipay transaction detection（来源识别与分派）

- **误解记账**：`ParserRegistry` 按包名分派（ParserRegistry.kt:25-34），未注册来源返回 `Unknown` 并保留样本；`AlipayParser` 三道闸：交易动词（无 → `Ignore`）、唯一金额+动词邻接+完成态、方向唯一（收支词同现 → 待确认，绝不默认支出）（AlipayParser.kt:18-23, 35-78）。
- **SmartLedger**：同样按包名取正则组（NotificationParser.kt:831-859），但失败统一 `null`，四类失败（格式不认识/非交易/营销/字段缺失）不可区分。
- **Seamless**：白名单两包，提出金额+方向词就记，方向猜不出**默认支出**（NotificationParser.kt:104）。
- **建议：保留现状。** 四态 `ParseResult`（Success/NeedsReview/Unknown/Ignore 各带中文 reason，ParseResult.kt:18-33）是误解记账的结构性优势，直接决定 §2 的三方分野。

### 3.5 completion-state judgement（完成态判定）——本轮重点

- **误解记账**：`TransactionPatterns.COMPLETION`（22 词，TransactionPatterns.kt:24-29）必须出现在金额**前 24 字符**内。两个已确认的问题：
  1. **后缀型模板判不了**：免密/自动扣款模板的完成词在金额后（§2.1 根因）→ 真实完成交易进待确认。
  2. **裸「扣款」过宽**：表内同时有「已扣款/扣款成功」和裸「扣款」。推演（**假想输入，非真实样本**）：「您的会员服务将于3月1日自动扣款50元」——「扣款」落在 50 元前窗内 → `completionBound=true` → **自动记一笔未来扣款**。同构风险也存在于收入侧的「到账/入账」（「预计明天到账100元」）。
- **SmartLedger**：`hasStrongPaymentSignal` 全文匹配模板短语（NotificationParser.kt:314-365）；「支付宝+付款」即算强信号（待付款订单也能过），「一笔N元的支出」直接 HIGH（待确认类文案也会静默入账）。
- **Seamless**：无完成态概念，方向关键词命中即入账。
- **建议：保留闸门结构；Phase 1 修复两个问题**——为「…元的免密/自动扣款支付」增加**金额后缀**完成态判定（以真实样本为锚的已验证模板路径），并把裸「扣款」收紧（保留「已扣款/扣款成功」），配「将于/预计/即将/待」负向上下文。第三方没有可抄的正确实现（见 §5.D）。

### 3.6 amount parsing

- **误解记账**：`MoneyParser` 评分制（STRONG+90/WEAK+60/￥+70/元+40，门槛 40，前两名额 15 分内判歧义；MoneyParser.kt:53-57,78-85,124-136），前 12/后 8 字符窗口，排除时间/日期/手机号/尾号/余额（:93-100），BigDecimal 字符串落库，明确不认 `$`（MoneyParser.kt:18）。对 ¥3.50：得分 100、唯一 ✓。
- **SmartLedger**：模板正则 + `isClear` 启发 + 卡尾遮罩（NotificationParser.kt:564-581, 692-700），`extractAmount` 第一个明确命中即返回（:587-626）——**无跨金额歧义处理**，「已支付¥9.00 已优惠¥1.00」靠正则顺序碰对；金额 `Double`。
- **Seamless**：第一个 `￥`/`元` 命中即用（NotificationParser.kt:123-131），无任何排除；`(amountYuan * 100).toLong()` 存在 `0.29*100→28` 型截断（研究文档已记录的真实 bug 类别；3.50 恰好精确）。
- **建议：保留现状**（评分 + 歧义明示 + BigDecimal 三项都是误解记账更强）。

### 3.7 merchant extraction

- **误解记账**：只认显式标签（付款给/转账给/收款方/付款方/商户/对方/收款人 + 冒号，2..16 字，TransactionPatterns.kt:49-59），否则 null——理由成立：标题「支付宝」「服务通知」当商户会污染历史学习。无障碍读到的商户**只补空字段**（TransactionRepository.kt:500-518）。
- **SmartLedger**：13 个模式（NotificationParser.kt:271-285），含支付宝真实的「在X消费/于X消费」句式与工行括号式——覆盖面最广；「来自X」「账号X扣款」偏宽松。
- **Seamless**：7 个模式 + **金额后跟什么都能当商户**（`[¥￥][\d.]+\s*[-—]?\s*(\S{2,})`，NotificationParser.kt:63）——研究文档已标【C】。
- **建议：保留现状；Phase 2 增加「你在{X}有一笔」**——仅锚定免密/自动扣款模板（真实样本里商户确实在文本里），有界（2..20 字）+ 显式锚（「你在」+「有一笔」），不引入 Seamless 式兜底。

### 3.8 accessibility enrichment（无障碍增强）

- **误解记账**：`EnhancedCaptureService` 仅微信、默认关、只读不点击不截屏；转账页金额 → `TransferCompletionCorrelator` 只**补全既有待确认项**且补完仍在待确认（EnhancedCapture.kt:118-156，EnhancedCaptureService.kt:26-39）；支付结果页商户 → `PaymentEventCorrelator` **只补空商户**（EnhancedCaptureService.kt:96-140）；Debug 才转储节点树。
- **SmartLedger**：无障碍采集没有；改用 `FloatingWindowService`（要 `SYSTEM_ALERT_WINDOW`）做确认弹窗——权限面更重。
- **Seamless**：`AccessibilityCaptureService` 读微信+支付宝 UI 树，Extractor 直接产出 `TransactionEntity` → **直接落库**（AccessibilityCaptureService.kt:111-122），仅 30 秒指纹短路防重复触发；Seamless 自己注释承认这是通知抓不到时的兜底。读支付宝转账详情页的 `AlipayTransferExtractor` 有收入信号词表与反向排除（AlipayTransferExtractor.kt:69-76），设计认真。
- **建议：保留现状。** Seamless「读树直接入账」违反本项目「无障碍结果不得直接成为事实」的诚实性原则，**不建议采用其模式**；其收入信号词表（已收钱/已存入余额宝…）可作未来扩展词库时的思路参考。

### 3.9 correlation（增强事件与既有数据关联）

- **误解记账**：`TransferCompletionCorrelator`（±30 分钟、同来源、待确认金额为空、对象一致或取最近；EnhancedCapture.kt:130-156）与 `PaymentEventCorrelator`（同额同源窗口内只补空商户）。SmartLedger 无此层；Seamless 用 ±60 秒去重「顺便」承担关联职责（见 3.10）。
- **建议：保留现状**（三方唯一，且与「只补不写」原则一致）。

### 3.10 dedup

- **误解记账**：指纹 = SHA-256(包名 | 通知key | postTime | 金额 | 原文)（Fingerprint.kt:13-19，TransactionRepository.kt:151-157），Room 唯一索引 + `onConflict IGNORE` → `SaveOutcome.DUPLICATE`；**无时间窗、无静默合并、无静默删除**；手动账改用随机 UUID 指纹（同额两笔真实消费都保留，TransactionRepository.kt:168-174）；待确认与转正共用同一指纹（转正后同一通知不会记第二遍，:319-331）。
- **SmartLedger**：时间窗合并——同额+同类型前提下，商户互含 120s / 同渠道双无商户 10s / 其余 60s（DedupHelper.kt:17-53）；命中即**不插入**，并在旧行上静默升级 method/merchant（:60-84）。**同额连续两笔真实消费（间隔 <60s、商户不互含）会被吞掉一笔。**
- **Seamless**：±60 秒同来源+同金额即跳过（TransactionRepository.kt:32-43），不比 type/merchant/key——**两笔不同的 ¥15 消费间隔 30 秒，第二笔静默消失**；跨渠道（银行短信 vs 支付宝）反而合并不了。
- **建议：坚决保留现状。** 「宁可不合并，不可静默吞账」是本项目被真实场景反复验证过的立场；时间窗方案的两家都踩了误杀坑。唯一注意点见 §5.D-2（摘要+子通知双记的理论敞口，需真实样本再动）。

### 3.11 pending / ambiguous handling

- **误解记账**：待确认**落 Room**（指纹唯一索引防同通知重复打扰），带金额（可 null）/方向（可 null）/中文原因/原文/parserId；确认转正与删行同事务、复用同一指纹防双记（TransactionRepository.kt:233-345）；无障碍可补金额但状态不变（:354-368）。
- **SmartLedger**：`PendingConfirmStore` 进程内 `ConcurrentHashMap` **上限 20 条、进程死即丢**（PendingConfirmStore.kt:23-53）——其确认页自己都有「确认信息已失效」分支；且 parse 返回 null 的通知**完全不产生待确认**（PaymentNotificationListener.kt:260-273）。
- **Seamless**：无待确认概念。
- **建议：保留现状。**「待确认是数据不是临时状态」已被对方源码反证（作者知道自己会丢）。

### 3.12 classification

- **误解记账**：四层建议（TransactionClassifier.kt:20-43, 84-120）：用户自动归类规则 → 用户金额+时段规则 → 学习到的商户偏好（只吃用户显式动作的证据，一账一证、可删）→ 关键词表（722 条）；**全部落空 = 未分类，无兜底**；推测与确认在数据层分开（`categoryOrigin` + `userConfirmed`）；收入/退款/转账只走自动规则层（`lowerLayers=false`）。
- **SmartLedger**：关键词组 + 商户覆盖表（SharedPreferences 隐式学习，UI 改一次分类就永久生效，不可查不可删）+ 兜底「其他」，分类当**事实**落库（SmartCategorizer.kt:153-234）。
- **Seamless**：关键词分类，落空给默认分类，当事实落库（CategoryClassifier.kt:73-83）。
- **建议：保留现状。**「未分类是可行动信号、其他是垃圾桶」的取舍已在 09-27 链路升级中定型，两家兜底做法会重新制造「错的分类被当成事实」问题。

### 3.13 persistence

- **误解记账**：Room v11 显式迁移链；金额 BigDecimal 字符串列；账单保留 rawNotificationText + 源通知 key/id（可追溯）；待确认独立表；备份/导入导出完整。
- **SmartLedger**：`Double` 金额；`notificationKey` 自造为 `包名:10秒墙钟桶:金额:类型`（NotificationParser.kt:814）——把去重语义藏进主键；研究文档记录其 DB version=1 无迁移。
- **Seamless**：`amountCents` 经 Double 相乘（截断类）；DB version=1；无唯一索引；**note 字段塞「[自动抓取] 」+ 原文前 80 字**（NotificationParser.kt:116）——把通知正文永久混进用户备注。
- **建议：保留现状。**

---

## 4. 场景矩阵（基于代码路径推演；标注 ⚠ 的推演无真实样本，不作为事实）

| # | 场景 | 误解记账 | SmartLedger | Seamless |
|---|---|---|---|---|
| 1 | 普通付款成功（微信固定句式，真样本） | Success（MEDIUM+） | HIGH 入账 | 入账 |
| 2 | 付款成功+金额+商户（`付款成功￥3.00 (AB)…`，Seamless 注释样本） | Success；merchant=null（无显式标签） | HIGH 入账；merchant 多半 null | 入账；商户正则命中但会把「(AB)湖北…」整段吃进 |
| 3 | **免密/自动扣款支付（¥3.50 真样本）** | **待确认**（§2.1） | **静默丢弃**（§2.2） | **自动入账、商户空**（§2.3） |
| 4 | 转账 | `TRANSFER_ONLY` → 待确认或 Success(TRANSFER)，不进收支统计 | 无独立类型，会进支出/收入 | `TRANSFER` 只是分类，type 仍是 EXPENSE/INCOME |
| 5 | 退款 | INCOME（退款词），单列不冲支出 | INCOME（退款词表）✓ | INCOME（关键词命中优先）✓ |
| 6 | 支付失败（无金额） | NeedsReview「没有读到金额」——可见但略噪 | 强信号闸丢弃 | 丢弃 |
| 7 | 余额不足 | 无交易动词 → `Ignore`（干净） | 丢弃 | 丢弃 |
| 8 | 待付款 / 即将扣款 / 扣款提醒 | ⚠️ **推演有假阳性敞口**：裸「扣款」在完成态表内，带金额即 Success 自动入账（§3.5） | 「将于」在噪声表+无强信号 → 丢弃（碰巧正确） | ⚠️ 有金额+「扣款」词 → **自动入账** |
| 9 | 签约/授权/开通自动扣款（「单笔限额500元」） | ⚠️ 同上敞口（「扣款」在「500元」前窗） | 多半丢弃 | 自动入账 |
| 10 | 聚合通知（摘要无金额） | groupKey 全展开逐条解析 ✓ | 首条 + 5 分钟回退 ⚠️ | 不处理 |
| 11 | 聚合摘要自带金额 | 直接解析 ✓ | 直接解析 ✓（退化照抄） | 不处理 |
| 12 | 同一通知多个 extras 字段都有金额 | 合并去重（长留短弃）+ 评分消歧 ✓ | 合并 + 第一个 clear 命中 ⚠️ | 只有一个字段可用 |
| 13 | 金额在 bigText / textLines / ticker | 全覆盖 ✓ | 基本覆盖 ✓ | 丢失 |
| 14 | 通知 + 无障碍同时出现（同一笔） | 只补字段不双记 ✓（指纹+只补空） | 无无障碍 | ⚠️ ±60s 内兜住，超窗双记 |
| 15 | 同额连续两笔真实消费（30 秒） | 两笔都记（指纹不同）✓ | ⚠️ 60s 窗静默合并（吞一笔） | ⚠️ ±60s 静默丢弃 |
| 16 | 同一通知重复投递 | 指纹唯一索引 → DUPLICATE ✓ | notificationKey 含 10 秒墙钟桶 ⚠️ | ±60s 挡住 ⚠️ |

---

## 5. 不能照搬专项检查（用户指定七项 + 一项附加）

1. **时间窗去重**：SmartLedger（10/60/120s 合并）与 Seamless（±60s）都有 → **不移植**，维持指纹唯一索引。
2. **吞真实重复消费**：两家的窗口都会吞同额连续消费 → 同上，不移植。
3. **过度依赖 Accessibility**：Seamless 读树直接落库 → 不采用其模式；误解记账「只读、只补、不落库」边界保持。
4. **merchant 缺失就不记账**：三家都不存在此行为（SmartLedger/Seamless 商户空照记）→ 无此风险，无需动作。
5. **过宽的交易完成判定**：SmartLedger「一笔N元的支出」→ HIGH、Seamless 无闸 → 不移植；**同时发现误解记账自己的裸「扣款」敞口（§3.5-2、§4 场景 8/9）——列入 Phase 1 修复**。
6. **安全性低于误解记账现状**：Seamless 把通知正文写进用户 note、读全部 App 通知；SmartLedger Double 金额、无迁移、确认项内存态 → 均不移植。
7. **许可证越界**：两家均 MIT（§1），无越界；仍按政策履行 attribution。
8. （附加发现）**模板关键词脆弱性活例**：SmartLedger 噪声表里的「点击查看」与真实模板「点**此**查看」一字之差——把「碰巧没误杀」当「设计正确」是危险的，误解记账修模板时必须以真实样本逐字为锚。

---

## 6. 建议清单

### A. 强烈建议做（自建为主，真实样本驱动）

1. **免密/自动扣款模板的完成态判定**（解决 ¥3.50 进待确认）：在 `AlipayParser` 增加金额**后缀**完成态判定——金额后紧跟「元的免密/自动扣款支付」（或按真实样本逐字锚定的等价模板）→ 视为已完成，走 `Success`；模板之外一切维持三道闸现状。先落真实样本 fixture + 回归测试，再改判定。
2. **收紧裸「扣款」+ 未来时防御**：`COMPLETION` 移除裸「扣款」（保留「已扣款/扣款成功」），并在完成态判定里加「将于/预计/即将/待」负向上下文；收入侧「到账/入账」同检。
3. **商户提取「你在{X}有一笔」**：仅锚定免密/自动扣款模板、有界（约 2..20 字）、显式双锚，失败即 null 不猜。

### B. 可参考、不值得直接移植

1. SmartLedger 渠道模板正则表的**组织方式**（一渠道一组、注释里放真实样例）——学实践，不搬代码。
2. SmartLedger 卡尾遮罩（`尾号XXXX→****`）——误解记账 `EXCLUDED_BEFORE` 已覆盖同类问题，思路一致。
3. SmartLedger `isMoreSpecificMethod` 渠道优先级——误解记账已用「只补空」表达更强语义。
4. Seamless 把真实样本格式写进解析器文件头注释的做法——值得学（误解记账的 `samples/` 机制更好，但文件头引样本有助读码）。

### C. 误解记账已更好，保留

指纹唯一索引去重（无时间窗）；持久化待确认 + 四态 ParseResult + 中文原因；extras 全量提取与合并归一；聚合 groupKey-only 无回退 + 遍历全部；BigDecimal 全链路；无障碍只补不落；推测≠事实的分类与学习；Room 迁移链与备份/导入导出。

### D. 三方都没解决、需要自己实现

1. **后缀型完成态模板**（免密/自动扣款）：SmartLedger 丢、Seamless 盲记、误解记账待确认——§6.A-1。
2. **聚合摘要自带金额 + 子通知同现的双记敞口**：误解记账指纹含通知 key，不跨通知去重——若摘要与子通知都带同一笔金额会记两笔。无真实聚合样本前**不动代码**；候选方案：同 groupKey+同金额短窗内的第二笔转待确认（不静默合并），拿到样本后验证再实施。
3. **无标签自由文本中的商户名**（「你在X有一笔」）：三家提取器都拿不到 → §6.A-3 模板化解决。

---

## 7. 建议修改顺序（按实际审阅结果排列，非模板套用）

- **Phase 1：完成态判定（最小风险、直接解决 ¥3.50）**
  1. 真实样本入库：`samples/2026-09-28-alipay-350-mypay.txt`（原文逐字）。
  2. `AlipayParser` 增加后缀完成态路径（仅已验证模板）+ `TransactionPatterns` 收紧裸「扣款」+ 负向词。
  3. 回归：解析器单测覆盖 真实样本=Success、「将于…扣款」=不 Success、原三道闸行为不变；JVM 全量回归。
- **Phase 2：商户提取**（依赖 Phase 1 的模板锚）：「你在{X}有一笔」+ fixture；失败路径维持 null。
- **Phase 3：待确认噪声治理**：「支付失败」类无金额通知的 `NeedsReview` → 是否降级 `Ignore`，需先补几条真实失败类样本再定，不提前猜格式。
- **Phase 4：聚合双记敞口**：等真实 `[N条]` 聚合样本（摘要+子通知同金额），再实施「第二笔转待确认」方案；此前只留测试与文档占位。
- **不动**：dedup（指纹方案）、无障碍边界、分类层、持久化层——均为误解记账已更优或无样本支撑的部分。

---

## 8. 证据索引（本轮实读文件）

误解记账：`notification/AlipayParser.kt`、`notification/TransactionPatterns.kt`、`notification/PaymentVerbs.kt`、`notification/PaymentSignal.kt`、`notification/ParserRegistry.kt`、`notification/NotificationProcessor.kt`、`notification/NotificationExtractor.kt`、`notification/NotificationNormalizer.kt`、`notification/GroupedNotificationResolver.kt`、`notification/ParseResult.kt`、`util/MoneyParser.kt`、`util/Fingerprint.kt`、`data/repository/TransactionRepository.kt`、`data/model/NormalizedNotification.kt`、`capture/EnhancedCapture.kt`、`accessibility/EnhancedCaptureService.kt`、`classify/TransactionClassifier.kt`、`classify/KeywordCategoryTable.kt`（头 50 行）、`classify/AutoCategoryRuleMatcher.kt`（头 80 行）、`settings/AppSettingsRepository.kt`（关键行）、`notification/WeChatNotificationListenerService.kt`（头 120 行）。
SmartLedger：`service/NotificationParser.kt`、`service/PaymentNotificationListener.kt`、`service/DedupHelper.kt`、`service/PendingConfirmStore.kt`、`service/SmartCategorizer.kt`。
Seamless：`notification/NotificationParser.kt`、`notification/PaymentNotificationListenerService.kt`、`notification/CategoryClassifier.kt`、`data/repository/TransactionRepository.kt`、`notification/accessibility/AccessibilityExtractor.kt`、`notification/accessibility/AlipayTransferExtractor.kt`、`notification/accessibility/AccessibilityCaptureService.kt`（关键行）。
既有研究底稿：`docs/research/SmartLedger与Seamless参考研究.md` §13（商户提取）、§14（收支/退款/转账）。

（完）
