# 自动记账识别升级设计

> 基准：HEAD `7d6bc27`、Room v13、JVM 351 / instrumentation 59 全绿。
> 参考材料：`docs/research/SmartLedger与Seamless参考研究.md`（第一手对照研究）
> ＋ **本地参考源码** `docs/reference-source/{SmartLedger-master,seamless-bookkeeping-main}`（只读，已加入 .gitignore）。
>
> **事实优先级：本地参考源码 > 研究文档 > 本文档。** 下文凡引用参考项目行为处，均已逐行对照本地源码核实，
> 证据见第 17 节「源码复核记录」。

---

## 0. 一句话结论

现有链路**比预期成熟得多**：六路文本提取、`[N条]` 归一化、四态 `ParseResult`、三档 `ParseConfidence`、
金额候选评分与卡号/余额防护、待确认表、指纹唯一索引都已经在位。本轮**不重构链路**，
只补四个真实缺口 + 收紧一处危险逻辑：

1. 通知捕获缺 `tickerText` 与 MessagingStyle；
2. 聚合摘要没有子通知枚举能力；
3. 无障碍只能读**转账**详情页，读不到**普通支付结果页**（→ 商户名永远是 null）；
4. 通知与无障碍之间没有关联层；
5. **`2.00–3.00 元 → 交通` 这条金额启发式必须删掉**（冰糖葫芦误分类的根因）。

---

## 1. 当前真实链路

### A. 微信普通支付

```
com.tencent.mm 通知
  ↓ NotificationListenerService.onNotificationPosted
  ↓ 包名白名单（从 ParserRegistry 派生，读取内容前丢弃无关 App）
NotificationExtractor.extract(sbn)
  extras: TITLE / TEXT / BIG_TEXT / TEXT_LINES / SUB_TEXT / SUMMARY_TEXT / INFO_TEXT / TEMPLATE
         + flags / group / groupKey / channelId + 通用 extras 快照
         ✗ tickerText  ✗ MessagingStyle messages
  ↓
NotificationProcessor.process(packageName, settings, extract)
  ├ 解析器开关闸（autoLedgerEnabled && parser.isEnabled）
  ├ 调试日志（原文 + PaymentHint 命中词；关掉全量时不存正文只存结构）
  ↓
NotificationNormalizer.normalize(data)      ← 与渠道无关
  ├ mergeBody：text/bigText/textLines/subText/summaryText/infoText
  │   互含时保留更长者（与 SmartLedger addIfNew 同思路，已实现）
  ├ 全角数字/冒号转半角、￥→¥、空白压缩
  └ 剥 [N条] 前缀，条数 → aggregatedCount          ← 只存不用，不推断语义（正确）
  ↓
ParserRegistry.parse → WeChatParser
  闸门：title == "微信支付"
  正则：(?:\[\d+条])?微信支付[:：]\s*已支付¥(?<![\d,])(\d+\.\d{2})(?!\d)
  → Success(amount, EXPENSE, merchant = null, HIGH)
  ↓
TransactionRepository.save
  ├ suggest()：AUTO_RULE → RULE → LEARNED → KEYWORD → HEURISTIC
  └ insert(fingerprint 唯一索引)
  ↓ Room
```

### B. 微信转账 / 红包

```
通知：[转账] 已被接收（无金额）
  ↓ WeChatParser：title != 微信支付 且 TRANSFER_ACCEPTED 命中
ParseResult.NeedsReview(amount = null, type = TRANSFER, merchant = title)
  ↓ NotificationProcessor.handleNeedsReview
pending_transactions（落库，不是内存）
  ↓ 用户打开微信转账详情页
EnhancedCaptureService.onAccessibilityEvent（需用户开启增强识别）
  ↓ WeChatTransferExtractor.extract：读 text + contentDescription，MoneyParser.uniqueAmount
CapturedFinancialEvent(NOTIFICATION? 否 → ACCESSIBILITY, type "TRANSFER")
  ↓ TransferCompletionCorrelator.match
   条件：pending 是 TRANSFER 且 amount == null 且同来源 且 |Δ| ≤ 30min
fillPendingAmount(id, amount)     ← 只补金额，**仍留待确认**
```

### C. 支付宝

```
支付宝通知
  ↓ 同一 NotificationProcessor + Normalizer
AlipayParser
  闸1 PaymentVerbs.detect != NONE（无交易动词 → Ignore）
  闸2 MoneyParser.scan 唯一金额 && 紧邻交易动词 && completionBound
  闸3 方向唯一（冲突 → NeedsReview，绝不默认支出）
  全过 → Success(MEDIUM)；否则 NeedsReview(LOW)  ← 无真机样本，故从严
```

### D. 银行通知

```
银行 App 通知（PREAMBLE 包名白名单）
BankPaymentParser
  闸1 looksLikeAccountActivity：尾号/账户/卡号/人民币 之一，否则 Ignore
  闸2 唯一金额 + 交易动词 + completionBound（银行特有动词只在「X 元」写法下放行）
  闸3 方向唯一
  → Success(MEDIUM) / NeedsReview(LOW)
```

### E. Accessibility 增强识别

```
EnhancedCaptureService（默认关闭）
  条件：packageName == com.tencent.mm && settings.enhancedRecognitionEnabled
  ↓ 读 rootInActiveWindow 全树（text + contentDescription）
WeChatTransferExtractor.extract
  ↓ 读不到金额 → DEBUG 下转储节点树（取证）
  ↓ 读到 → TransferCompletionCorrelator → 只补 TRANSFER 待确认项的金额
```

**E 的边界（本轮核心问题之一）**：只处理**转账详情页**，`eventType` 硬编码 `"TRANSFER"`，
关联条件显式要求 `pending.transactionType == TRANSFER`。
**普通支付结果页（支付成功 ¥27.50 遇见小面）完全读不到**，商户名因此永远是 null。

---

## 2. SmartLedger 值得借鉴的点（引自研究文档，已核实）

| # | 点 | 我们是否已有 |
|---|---|---|
| 1 | 六路文本提取 + 互含去重保留更长者 | ✅ 已有（`mergeBody`） |
| 2 | `[N条]` 四种括号 + 全角数字归一 | ✅ 已有 |
| 3 | 噪声词表「每天5元干饭」这类真实噪声 | 🟡 部分（`PaymentHint` 只是调试提示，不是闸门） |
| 4 | 「不能仅因出现『微信支付』+『元』就放行」，必须带确认动词 | ✅ 已有（微信要求完整句式，支付宝/银行要求完成态短语） |
| 5 | 聚合取证字段 flags/groupKey/key | ✅ 已有（研究文档 §7.4 的盲区已补） |
| 6 | 模糊账单确认页（可改 + 展示原文） | ✅ 已有（待确认页 + 展开显示通知原文） |
| 7 | `activeNotifications` 组内子通知枚举 | 🔴 **缺** |
| 7b | `ParseConfidence` + `assessConfidence()`（不确定则进确认页） | ✅ 已有（`ParseResult` + `ParseConfidence`） |
| 8 | `isCreditProductPayment`（白条/花呗等不记账） | 🔴 缺（非本轮范围，记为已知缺口） |

## 3. Seamless 值得借鉴的点（引自研究文档，已核实）

| # | 点 | 我们是否已有 |
|---|---|---|
| 1 | release 日志 DEBUG 门控，PII 不落 logcat | ✅ 已有 |
| 2 | 「不确定则跳过」写成显式原则 | ✅ 已有（方向不默认、金额不猜） |
| 3 | 金额正则强制带「元」 | 🟡 部分（`MoneyParser` 用 markers 判定） |
| 4 | 规则顺序敏感 + 注释写明理由 | ✅ 已有 |
| 5 | 把上下文文本喂进分类器 | ✅ 已有（`keywordText`） |
| 6 | 无感记账的**无障碍采集实现** | ❌ **禁止借鉴**（研究文档 §22 列为【C】级） |

## 4. 当前缺失能力（本轮要做）

| # | 缺口 | 影响 |
|---|---|---|
| 1 | `tickerText` / MessagingStyle 未提取 | 少数机型把正文只放在 ticker / MessagingStyle 里，会整条漏掉 |
| 2 | 无聚合子通知枚举 | 摘要只有 `[N条]` 而无金额时，真实金额读不到 |
| 3 | 无障碍只认转账 | **普通微信支付永远没有商户名** |
| 4 | 无通知↔无障碍关联层 | 即使读到了商户也补不进已有账单 |
| 5 | **金额启发式 `2.00–3.00 → 交通`** | **¥3 冰糖葫芦被自动归为交通**（误分类根因） |
| 6 | 关键词表偏窄 | 「遇见小面」这类词命中不了 |

---

## 5. 目标架构

```
┌─ A. Capture ────────────────────────────────────────────────┐
│ NotificationCapture（已有 NotificationExtractor）             │
│   + tickerText、MessagingStyle messages                      │
│ AccessibilityCapture（已有 EnhancedCaptureService）           │
│   职责：只取原始输入，不做分类、不写库                          │
└──────────────────────────────────────────────────────────────┘
                          ↓
┌─ B. Parse ──────────────────────────────────────────────────┐
│ NotificationNormalizer（已有）→ GroupedNotificationResolver（新）│
│   GroupedNotificationResolver：                              │
│     · 判 isGroupSummary / [N条]                              │
│     · 摘要无金额时才枚举子通知                                 │
│     · 只取【同 groupKey】的子通知，逐个产出候选（不是取一条）    │
│     · 每个候选必须有支付信号 + 唯一金额                         │
│     · ✗ 不做「同包 N 分钟任意通知」回退（会安错金额）            │
│       SmartLedger 有此回退，作者注释的理由是「部分机型摘要与子   │
│       通知 groupKey 不一致」——理由成立，但代价是把别的交易的金额  │
│       安到这笔上。**误记金额比漏账更糟**（漏账对账时能发现），     │
│       所以这里宁可返回空。                                       │
│ ParserRegistry → WeChatParser / AlipayParser / BankPaymentParser│
│   输出统一 ParseResult（已有）                                 │
└──────────────────────────────────────────────────────────────┘
                          ↓
┌─ C. Enrich ─────────────────────────────────────────────────┐
│ WeChatPaymentResultExtractor（新）：普通支付结果页             │
│   前置信号：微信包名 && 完成态短语 && 唯一金额                   │
│   输出：amount + merchant 候选（无唯一候选则不猜）              │
└──────────────────────────────────────────────────────────────┘
                          ↓
┌─ D. Merge ──────────────────────────────────────────────────┐
│ PaymentEventCorrelator（新，替代仅支持 TRANSFER 的旧关联器）    │
│   只做**补字段**，绝不新建第二笔                                │
└──────────────────────────────────────────────────────────────┘
                          ↓
┌─ E. Dedup ──────────────────────────────────────────────────┐
│ 第一层 指纹唯一索引（已有，零误杀）                             │
│ 第二层 key 级幂等（新）：同一 notificationKey 二次回调视为更新   │
│ ✗ 不做「X 秒内同额即同一笔」                                    │
└──────────────────────────────────────────────────────────────┘
                          ↓
┌─ F. Classify ───────────────────────────────────────────────┐
│ AUTO_RULE → RULE → LEARNED → KEYWORD → （删除 HEURISTIC）      │
│ 落空 = 未分类。**不再用金额猜分类**                             │
└──────────────────────────────────────────────────────────────┘
                          ↓
┌─ G. Persist ────────────────────────────────────────────────┐
│ TransactionRepository → Room（已有）                          │
└──────────────────────────────────────────────────────────────┘
```

## 6. 新增类

| 类 | 包 | 职责 |
|---|---|---|
| `PaymentSignal` | `notification` | 强支付信号 + 营销/非支付噪声词表，供组解析与无障碍共用 |
| `GroupedNotificationResolver` | `notification` | 判定聚合摘要 + 枚举同 groupKey 子通知，产出候选 |
| `GroupResolution` | `notification` | 解析结果：`SINGLE` / `SUMMARY_WITH_CHILDREN` + children |
| `WeChatPaymentResultExtractor` | `capture` | 普通支付结果页 → amount + merchant 候选 |
| `PaymentEventCorrelator` | `capture` | 通知账单 ↔ 无障碍事件补齐（金额/商户） |

## 7. 修改类

| 类 | 改动 |
|---|---|
| `NotificationData` | + `ticker: String?`、`messages: List<String>` |
| `NotificationExtractor` | 提取 ticker 与 MessagingStyle |
| `NotificationNormalizer` | ticker / messages 进入合并池（互含去重规则不变） |
| `WeChatNotificationListenerService` | 摘要通知走 GroupedNotificationResolver |
| `EnhancedCaptureService` | 普通支付结果页走新提取器；补商户 |
| `TransactionClassifier` | **删除 `heuristic()`**（金额+时段启发式） |
| `KeywordCategoryTable` | 补通用语义词（面馆/小吃/糖酒葫芦/奶茶/停车/ETC…） |
| `TransactionDao` / `TransactionRepository` | 新增「按指纹窗口找可补全账单」与「补商户」 |
| `TransactionEntity` | 复用现有 `merchant` 列，**不加新列、不动 schema** |

> **Room schema 不动**：本轮的补全都写进已有的 `merchant` / `amount` 列，无需迁移。

## 8. 数据流（关键三条）

```
① 微信普通支付
   通知 → 微信支付 已支付¥27.50 → 立即入账（amount 27.50, merchant null, 未分类）
   ↓ 用户打开微信支付结果页（2 秒内）
   无障碍 → 支付成功 / ¥27.50 / 遇见小面
   ↓ PaymentEventCorrelator：同 source + 同金额 + Δ≤120s + merchant 当前为 null
   补 merchant = 遇见小面（**不新建账单**）
   ↓ 若已分类则不动分类；未分类则按新 merchant 重跑分类 → 餐饮

② 微信支付摘要无金额（[N条] 且正文无金额）
   GroupedNotificationResolver → activeNotifications 中同 groupKey 的子通知
   → 逐个候选：必须有支付信号 + 唯一金额 → 每个子通知各产出一笔
   （✗ 不退回「同包 5 分钟任意通知」）

③ 微信转账（现状保持）
   通知 → NeedsReview(amount null, TRANSFER) → 无障碍补金额 → 仍留待确认
```

## 9. 去重策略

| 层 | 判据 | 动作 | 误杀风险 |
|---|---|---|---|
| 1 | fingerprint 唯一索引（现有） | 静默不入账 | 无 |
| 2 | 同一 `notificationKey` 二次回调 | 视为更新，不产生第二笔 | 无 |
| 3 | 通知↔无障碍 | 不产生第二笔，**只补字段** | 无（补字段不是新建） |

**明确不做**：Seamless 的「±60s 同来源同额即同一笔」、SmartLedger 的「10/60/120s 静默合并」。
两笔 ¥15 奶茶间隔 30 秒必须记成两笔。

## 10. Merge 策略（PHASE 11 的 A/B 选择）

**选 B：通知先落库，无障碍后补字段。**

理由：
- **A（先 pending 再入账）会引入新的丢账风险**：无障碍要用户手动开启、要恰好停在结果页，
  绝大多数情况下根本不会触发；把入账押在它身上，等于每笔微信支付都可能永远停在待确认。
  研究文档 §22 已把 SmartLedger 的「待确认存内存」列为不该学的设计，A 是同一个陷阱的另一半。
- B 的失败模式是**降级而非丢数据**：无障碍没来 → 账单照样是正确金额的未分类支出；
  来了 → 补上商户。任何一步失败都不会少一笔账。
- B 与现有设计一致：`TransferCompletionCorrelator` 也只在既有待确认项上补字段，从不新建。

**补字段的两条硬约束**：
1. **只补空**：`merchant == null` 才写，绝不覆盖已有商户；
2. **可解释**：补写后 `categoryOrigin` 保持原样，不伪装成用户确认。

## 11. 分类策略

```
1. AUTO_RULE    用户显式规则
2. RULE         用户确认过的金额+时段规则
3. LEARNED      学习到的习惯（阈值见 CategoryLearningPolicy，**本轮不动**）
4. KEYWORD      商户/上下文关键词（本轮扩充词表）
5. ——           金额启发式**删除**
6. 未分类
```

**删除的理由**：`2.00–3.00 元 → 交通` 把 ¥3.00 的冰糖葫芦记成交通；`中午 ≤100 元 → 餐饮`
把中午买的任何东西都记成餐饮。金额本身信息量太低——¥3 可能是公交、冰糖葫芦、矿泉水、
打印、停车费、手续费。**没有商户、没有可靠上下文时必须落未分类**，让用户自己补一次，
而不是给一个大概率错的分类（错分类还会污染统计，并可能被顺手确认成规则）。

## 12. 风险

| 风险 | 缓解 |
|---|---|
| GroupedNotificationResolver 安错金额（SmartLedger 的教训） | 只取**同 groupKey** 子通知；每个候选必须有支付信号 + 唯一金额；**不做同包时间回退** |
| 无障碍读错商户 | 要求「完成态短语 + 唯一金额 + 唯一商户候选」三者齐备，任一不满足就不补 |
| 删除金额启发式后未分类变多 | 这是**期望结果**：未分类是可行动信号，错分类是污染。用关键词表扩充抵消一部分 |
| 补商户时机与用户编辑竞争 | 只在 `merchant == null` 时写；用户已填过就不动 |
| 真实微信无障碍树结构未知 | **不写死 viewId**，只用可见文本 + 顺序关系；未真机验证的部分明确标注 |

## 13. 不会修改的功能

账单导入 / CSV / Excel / Backup / Restore / 预算 / 统计 / 自定义分类 / 开发者声明 /
账单长图 / 设置页整体 UI / `CategoryLearning` 的算法与阈值 / Room schema / 现有解析器的
判定原则（方向不默认、金额不猜、格式不认识就不入账）。

## 14. 测试方案

| 层 | 用例 |
|---|---|
| 提取 | ticker、MessagingStyle、各 extras 组合、坏键不炸 |
| 归一化 | ticker/messages 进合并池、互含去重仍保留更长者 |
| 组解析 | 摘要 + 同 groupKey 子通知 → 多笔候选；**非同 groupKey 不采用**；子通知无支付信号不采用；摘要自带金额时不枚举 |
| 信号 | 强支付信号命中、营销词过滤 |
| 金额 | 已有用例保持；新增「尾号/卡号后的数字不当金额」回归 |
| 无障碍 | 支付结果页 → amount + merchant；缺完成态短语 → 不产出；多商户候选 → 不猜 |
| 关联 | 同额同源补商户；已有商户不覆盖；超窗不补；**不新建第二笔** |
| 分类 | **无商户 → 未分类**（¥3 不再变交通）；有商户关键词 → 命中；学习优先级不变 |
| 回归 | 现有 351 JVM + 59 instrumentation 全绿 |

## 15. 分阶段 commit

| Stage | 内容 | commit |
|---|---|---|
| 1 | PaymentSignal + 组解析 + ticker/MessagingStyle | `refactor: harden payment notification capture` |
| 2 | 金额/商户解析可靠性 | `fix: improve payment parsing reliability` |
| 3 | WeChatPaymentResultExtractor | `feat: enrich wechat payments from accessibility` |
| 4 | PaymentEventCorrelator | `feat: correlate notification and accessibility payments` |
| 5 | 去重（key 级幂等） | `fix: improve payment deduplication` |
| 6 | 删金额启发式 + 扩关键词 | `fix: make automatic categorization conservative` |
| 7 | 完整回归 + 文档 | `docs: record auto bookkeeping redesign` |

## 16. 真机待验证清单（PHASE 24 诚实边界）

1. 微信支付结果页的真实无障碍树里，商户名以什么形式出现（text？contentDescription？）
2. `[N条]` 的 N 是未读数还是交易聚合数（连续两笔支付看 N 是否跳变）
3. 那条真实通知的 `flags` 是否含 `FLAG_GROUP_SUMMARY`
4. 微信是否会更新同一通知（同 key 二次回调）
5. 营销/企业号噪声的真实文案形态
6. 摘要与子通知的 `groupKey` 在目标机型上是否一致（不一致则子通知枚举会返回空——
   这是**有意的保守**，不是缺陷；届时需要的是换一种同组判据，而不是退回时间窗）

**在此之前，`GroupedNotificationResolver` 与 `WeChatPaymentResultExtractor` 都按
「宁可不动手，也不猜」实现**：证据不足时返回空，不做任何写入。

---

## 17. 源码复核记录（本地参考源码逐行核对）

> 复核时间：本轮。被核对文件：`docs/reference-source/` 下两个仓库（只读）。
> 结论：**研究文档的描述与源码一致**，本文档据此无需推翻，只补三处细节（见 §17.4）。

### 17.1 SmartLedger 逐项核对

| 论断 | 源码证据 | 结论 |
|---|---|---|
| 六路文本提取 | `PaymentNotificationListener.kt` 442–461 行：`EXTRA_TEXT` / `EXTRA_BIG_TEXT` / `EXTRA_TEXT_LINES` / `EXTRA_SUB_TEXT` / `EXTRA_SUMMARY_TEXT` / `EXTRA_INFO_TEXT` / `EXTRA_MESSAGES`，外加 134 行 `tickerText` | ✅ 属实，且**比研究文档列的还多**（`EXTRA_TITLE_BIG`、MessagingStyle） |
| 互含去重保留更长者 | 同文件 `addIfNew()` | ✅ 属实 |
| 聚合补全 | 491–545 行 `enrichPaymentTextFromGroup()`：`activeNotifications` → 同包、排除自身、排除 `FLAG_GROUP_SUMMARY` → 先同 `groupKey`/`group`，**再退化为同包 5 分钟** | ✅ 属实 |
| 只取一条子通知 | 508 行 `pickFrom()`：`for (child in list) { … return … }` | ✅ 属实，**结构性漏账** |
| 去重三档窗口 | `DedupHelper.kt`：`SAME_CHANNEL_NO_MERCHANT_MS=10s`、`BASE_WINDOW_MS=60s`、`MERCHANT_WINDOW_MS=120s`；判据含 `amountCents + type + merchant 互相包含` | ✅ 属实（研究文档的「10/60/120」正确） |
| 静默改写已有记录 | `mergeIfDuplicate()` 直接 `dao.update(existing.copy(...))` | ✅ 属实 |
| 强支付信号 | `NotificationParser.kt` 314 行 `hasStrongPaymentSignal()`，注释明写「不能仅因出现『微信支付』+『元』就放行（企业号『每天5元干饭』会误伤）」 | ✅ 属实 |
| 营销/非支付过滤 | 371 行 `isPromotionalOrNonPayment()`，含 `每天\d+元`、`\d+元请你`、`\d+元干饭` 等正则与长词表 | ✅ 属实，**词表比研究文档摘录的更全** |
| 置信度与确认 | `ParseConfidence` 枚举 + 809 行 `assessConfidence()` + `ConfirmPaymentActivity` | ✅ 属实 |
| 分类 = 关键词 + 用户覆盖 | `SmartCategorizer.kt`：`categoryRules` 关键词表 + `merchant_cat_` 前缀的 SharedPreferences 覆盖表（`saveMerchantCategory`） | ✅ 属实。**是 `merchant → 最后一次 categoryId` 的覆盖，没有频次/冲突处理** |

### 17.2 Seamless 逐项核对

| 论断 | 源码证据 | 结论 |
|---|---|---|
| 只读 `android.title` / `android.text` | `PaymentNotificationListenerService.kt` 44–45 行，仅此两行取 extras | ✅ 属实（bigText / textLines / ticker / MessagingStyle 一概不看） |
| 无障碍只覆盖转账/红包/支付宝转账 | `AccessibilityCaptureService.kt` 41–48 行注册表：微信 → `WechatTransferExtractor` + `WechatRedPacketExtractor`；支付宝 → `AlipayTransferExtractor`。**没有任何普通消费提取器** | ✅ 属实 |
| 无障碍**不提商户** | `WechatTransferExtractor.kt` 返回 `merchant = ""` | ✅ 属实 —— **比研究文档说的更彻底：连转账都不提商户** |
| 方向默认支出 | `NotificationParser.kt` 104 行 `else -> TransactionType.EXPENSE` | ✅ 属实 |
| 浮点截断 | `(amountYuan * 100).toLong()`（NotificationParser 112 行、WechatTransferExtractor 44 行） | ✅ 属实 |
| 去重 ±60s 同源同额 | `TransactionRepository.insertIfNotDuplicate()`：`windowStart = ts-60s`、`windowEnd = ts+60s`，查询只比 `source + amountCents` | ✅ 属实，**不含 type** |
| 分类纯关键词 | `CategoryClassifier.classify(merchant, contextText)`：顺序匹配关键词表 | ✅ 属实 |
| 备注污染 | `WechatTransferExtractor` 写 `note = "[无障碍] 微信转账入账"` | ✅ 属实 |

### 17.3 对本轮设计的影响

**没有影响 —— 设计成立。** 三条最关键的前提都被源码证实：

1. **Seamless 的无障碍不能给普通微信支付补商户**（连转账都不提商户）→ 本轮必须自己实现
   `WeChatPaymentResultExtractor`，不能指望参考项目。
2. **SmartLedger 的聚合补全有两个已知缺陷**（只取一条 + 同包 5 分钟回退）→ 本轮实现时
   遍历全部、且**不做时间回退**，并且这两条都要有对应测试锁住。
3. **两家的去重都会误杀同额连续消费** → 本轮只做「指纹」与「补字段」，不引入时间窗合并。

### 17.4 对本文档的三处修正

1. **§2 补充**：SmartLedger 的文本提取还包含 `EXTRA_TITLE_BIG` 与 MessagingStyle；它的置信度机制
   （`ParseConfidence` + `assessConfidence`）是真实存在的，AutoLedger 已有等价物。
2. **§5 补充**：SmartLedger 的「同包 5 分钟回退」**有作者写下的理由**（部分机型摘要与子通知
   `groupKey` 不一致）。本文档不是因为没看到理由才拒绝它，而是权衡后认为
   **误记金额的代价高于漏账** —— 漏账在对账时能被发现，错账会被当成事实留下。
3. **§16 补充**：若目标机型上 `groupKey` 确实不一致，子通知枚举会返回空。这是**有意的保守**，
   届时应换一种同组判据（如 `notification.group`），而**不是**退回时间窗。

---

## 18. 实施状态（本轮已完成）

| Stage | 内容 | commit | 状态 |
|---|---|---|---|
| 1 | ticker / MessagingStyle 提取、GroupedNotificationResolver、PaymentSignal | `23f0c11` | ✅ |
| 2 | 金额解析：千位逗号（严格三位分组） | `94dc3b4` | ✅ |
| 3 | WeChatPaymentResultExtractor | `3a467c5` | ✅ |
| 4 | PaymentEventCorrelator + 无障碍补商户 | `24b2823` | ✅ |
| 5 | 去重：展开幂等 + 拒绝时间窗合并 | `deb878f` | ✅ |
| 6 | 删除金额启发式 + 扩充关键词 | `bec1543` | ✅ |

### 实施中修正的设计

1. **WeChatParser 的千位逗号不能只写逗号分支。** 第一版把金额正则改成
   `\d{1,3}(?:,\d{3})*\.\d{2}`，结果 `¥123456.78`（无分隔符的大额）**直接落空**——
   既有的 `readsAmountsWithLeadingZerosAndLargeValues` 用例当场抓到。
   正确写法是两条分支并存：`\d{1,3}(?:,\d{3})+\.\d{2}|\d+\.\d{2}`。
2. **MessagingStyle 的内层键不是 `EXTRA_TEXT`。** 实测（API 34 模拟器）消息 Bundle 用的键是
   `text`；按 `android.text` 读会**一条都读不到且不报错**。改为按键列表回退。
3. **Java 字符类里 `[[` 会被当成嵌套类。** `Regex("""[[［【(（]...""")` 抛
   `Unclosed character class`，必须写成 `[\[［【(（]`（既有的 `NotificationNormalizer` 就是转义写法）。
4. **诊断标题有个「不得出现正文词」的既有约束**（不得含 金额/商户/原文/extras/正文）。
   新标题「聚合通知：摘要无金额…」撞上「金额」，已改写。

### 与设计文档的偏差

无功能性偏差。三处实现细节见上（都是「设计对、实现要小心」的层次）。
