# SmartLedger 与 Seamless 参考研究

> 研究对象：`D:\ledger reference\SmartLedger-master`（SmartLedger v1.0.28 源码）、
> `D:\ledger reference\seamless-bookkeeping-main`（Seamless / 无感记账）。
> 对照基准：AutoLedger **当前真实状态**（`PROJECT_CONTEXT.md`，0.2.1 / Room v4 / OPPO 真机未记账根因待定位）。
> 研究日志：`CLAUDE_RESEARCH_LOG.md`（条目 001–006）；接力状态：`CLAUDE_HANDOFF.md`。
> 本轮**未修改 AutoLedger 任何源代码**。
>
> **2026-09-28 政策更新**：本报告写作时执行「默认按【A】独立实现」的旧原则，文中全部【A】/【B】/【C】分级与相关表述是当时的历史决策记录，正文保持原样未改写。该默认原则已废止：现行开源复用政策见 `PROJECT_CONTEXT.md` 第 1 节——MIT 许可证允许范围内可直接参考、复用、移植、改写两项目实现（第 23 章的 License/Copyright 义务照旧履行）；【C】级清单与 AutoLedger 硬约束不受影响，依然不得采用。

---

# 1. 执行摘要

**最重要的六条结论：**

**一、`[N条]` 的语义问题，两个参考项目都没有解决。**
SmartLedger 对 N **完全不做判断**——它既不认为 N 是未读数，也不认为 N 是交易聚合数，
只把「文本里出现 N条 字样」当作「这条通知可能被折叠、真实金额可能在同组子通知里」的**弱启发式信号**。
Seamless 则**完全不处理**聚合通知。
**所以不要指望参考项目替 AutoLedger 回答「N 是未读数还是交易数」，这个问题仍然只能靠真实样本。**

**二、SmartLedger 的「聚合补全」有结构性漏账。**
`enrichPaymentTextFromGroup()` 里的 `pickFrom()` **第一个命中子通知就 `return`**，
若 `[N条]` 真聚合了 N 笔交易，它**最多只记 1 笔**，其余 N-1 笔静默漏记。全源码无拆成 N 笔的机制。

**三、对 AutoLedger 的真实样本，SmartLedger 的补全根本不会触发。**
样本 `[11条]微信支付: 已支付¥9.00` 剥离前缀后已有 `已支付¥9.00`，
`hasPayableAmountSignal()` 命中 → `needGroupEnrich=false` → 直接记 ¥9.00 一笔，不追问另外 10 条。
**这说明参考项目的方案在 AutoLedger 的真实场景下退化成了「照抄摘要金额」。**

**四、两个参考项目的自动分类都建立在「商户名拿得到」这个前提上，而这个前提已被 AutoLedger 真机证伪。**
SmartLedger 靠商户关键词 9 组、Seamless 靠商户 + 通知全文关键词 10 组。
AutoLedger 的真实微信支付通知**没有商户名**（扫商户码付款也没有）。
**结论：参考项目的分类器对 AutoLedger 的微信场景基本失效，不值得抄；值得抄的是它们的「优先级结构」和「顺序敏感规则」。**

**五、AutoLedger 当前在三件事上比两个参考项目都更正确，不要被「成熟项目」带偏：**
1. **金额用 BigDecimal 字符串落库**——SmartLedger 用 `Double`，Seamless 用 Long 分但实现有 `0.29*100→28` 截断 bug。
2. **推断不伪装成事实**——两项目都把自动分类直接当事实写库，AutoLedger 有五态区分且显式勾选才学习。
3. **fingerprint 唯一索引 + Room 迁移链**——两项目都是 `version=1`、`exportSchema=false`、无 unique 索引、无 Migration。

**六、真正的差异化空位是「官方账单导入 + 自动对账」。**
全仓 grep 确认：**两个参考项目都没有官方账单导入，也都没有自动对账**。
SmartLedger 的 CSV 导入只认自己导出的格式。这块没人占坑，且正好补上「微信通知无商户名」的信息缺口。

---

# 2. 项目与 License

## 2.1 SmartLedger

| 项 | 值 |
|---|---|
| 目录 | `D:\ledger reference\SmartLedger-master` |
| License | **MIT** |
| Copyright | `Copyright (c) 2026 SmartLedger` |
| NOTICE | **无** |
| COPYING | **无** |
| 源码文件头版权 | **无**（`.kt` 直接从 `package` 开始） |
| 自述版本 | README 写 v1.0.24；`build.gradle.kts` 实为 **versionName 1.0.28 / versionCode 29** |
| 规模 | 60 个 `.kt` |
| 允许修改 | ✅ |
| 允许再分发 | ✅ |
| 允许商用 | ✅ |
| 专利条款 | **无**（MIT 不含 express patent grant，与 Apache-2.0 不同） |
| 复用需保留 | 根目录 LICENSE 全文 + 上述 Copyright 行 |

依赖：AndroidX（Compose BOM / core-ktx / lifecycle / activity-compose / navigation / material3 / material-icons-extended）+ Room + `androidx.work:work-runtime-ktx:2.10.0`。**无第三方非 AndroidX 库，无 GPL/AGPL。**

## 2.2 Seamless Bookkeeping（无感记账）

| 项 | 值 |
|---|---|
| 目录 | `D:\ledger reference\seamless-bookkeeping-main` |
| License | **MIT** |
| Copyright | `Copyright (c) 2026 Dyki` |
| NOTICE / COPYING | **无** |
| 源码文件头版权 | **无** |
| 自述状态 | README 明写「MVP 阶段，解析规则覆盖率约 80%」 |
| 规模 | 47 个 `.kt` |
| 允许修改 / 再分发 / 商用 | ✅ / ✅ / ✅ |
| 专利条款 | **无** |
| 复用需保留 | 根目录 LICENSE 全文 + 上述 Copyright 行 |

依赖：AndroidX + Room + Hilt（Apache-2.0）+ kotlinx-coroutines（Apache-2.0）+ **Vico** 图表库（MIT）+ DataStore。**无 GPL/AGPL/商业 SDK。**

## 2.3 知识产权总判定

**两项目法律上都可【B】级复用**（保留 LICENSE + Copyright 即可）。
但按「理解实现 → 按 AutoLedger 架构独立实现」的默认原则，**本报告全部按【A】处理**。

必须【C】（禁止任何形式复用）：
- Seamless 的 `notification/accessibility/*` 全部 7 个文件 —— 读取微信/支付宝 UI，**直接违反 AutoLedger 硬约束**。
- SmartLedger 的 `UpdateChecker` / `REQUEST_INSTALL_PACKAGES` 自更新链路 —— 与「不申请无关权限、数据不出本机」承诺冲突。

**禁止通过改变量名 / 改函数名 / 改结构 / AI 重写来规避许可证**——那既不道德也不改变衍生作品性质。

---

# 3. 三项目功能矩阵

状态图例：✅ 完整实现 · 🟡 部分实现 · 🔴 未实现 · ❓ README 宣称但源码暂未确认

| 功能 | AutoLedger | SmartLedger | Seamless |
|---|---|---|---|
| 微信通知监听 | ✅ | ✅ | ✅ |
| 支付宝通知监听 | 🔴 | ✅ | ✅ |
| 银行通知（App） | 🔴 | ✅ | 🔴 |
| 短信（SMS） | 🔴 | ✅ | ✅ |
| 收入识别 | 🔴 | ✅ | ✅ |
| 支出识别 | ✅ | ✅ | ✅ |
| 退款识别 | 🔴 | ✅ | ✅ |
| 转账识别 | 🔴 | 🟡（只作关键词，无独立类型） | 🟡（只作分类，无独立类型） |
| 手动记账 | 🔴（仅编辑/删除已有） | ✅ | ✅ |
| 通知聚合处理 | 🟡（剥离 `[N条]` 前缀） | 🟡（组补全，但只取一条） | 🔴 |
| `[N条]` 语义判定 | 🔴 **未确认** | 🔴 **刻意不判断** | 🔴 |
| 微信聚合通知补全 | 🔴 | 🟡 | 🔴 |
| Notification Group 使用 | 🔴 | ✅（FLAG_GROUP_SUMMARY + groupKey） | 🔴 |
| 通知去重 | ✅（fingerprint 唯一索引） | 🟡（应用层三档时间窗） | 🟡（±60s 同源同额） |
| 跨渠道去重 | 🔴 | ✅（静默合并） | 🟡（同 source 才比） |
| 分类 | ✅（金额+时段） | ✅（商户关键词） | ✅（商户+全文关键词） |
| 用户学习分类 | ✅ **显式勾选** | 🟡 隐式（改过就记） | 🔴 未实现 |
| 分类规则管理 | ✅ 可查看/删除 | 🔴 无 UI | 🔴 |
| 待确认账单 | 🟡（旧版待复核） | ✅（UNCERTAIN 弹窗） | 🔴 |
| 低置信度 | 🟡（五态） | 🟡（解析期二值，不落库） | 🔴 |
| 商户识别 | 🔴（恒 null，实测无） | 🟡（13 条正则，依赖文本） | 🟡（7 条正则） |
| 账单编辑 | ✅ 金额/商户 | ✅ 金额/商户/渠道/分类 | 🟡 |
| 账单删除 | ✅ | ✅ | ✅ |
| 统计 | ✅ 按月+分类状态 | ✅ 日/周/月/年+占比+排行+趋势 | ✅ 饼图+柱状+明细 |
| 预算 | 🔴 | ✅ 月总+分类预算 | ✅ 月总+分类预算 |
| 搜索 | 🔴 | ✅ | 🔴（仅分类筛选） |
| 账单导入 | 🔴 | 🟡 **仅自有 CSV** | 🔴 |
| 账单导出 | 🔴 | ✅ CSV | 🔴 |
| 官方账单导入 | 🔴 | 🔴 **无** | 🔴 **无** |
| 自动对账 | 🔴 | 🔴 **无** | 🔴 **无** |
| 备份 | 🔴 | ✅ MediaStore 公共目录 | 🔴 |
| 恢复 | 🔴 | ✅（含 SAF Uri） | 🔴 |
| 自动备份 | 🔴 | ✅ 每周 WorkManager | 🔴 |
| 后台保活 | 🟡（服务连接日志） | ✅ 五层 | 🟡 纯占位前台服务 |
| 开机自启 | 🔴 | ✅ | 🔴 |
| 前台服务 | 🔴 | ✅ SPECIAL_USE | ✅ DATA_SYNC |
| 电池优化提示 | 🔴 | ✅ REQUEST_IGNORE_BATTERY_OPTIMIZATIONS | 🔴 |
| 国产 ROM 适配 | 🔴 | 🟡 通用策略，**无厂商分支代码** | ❓ README 称 6 家引导，实为设置页文案 |
| 隐私保护 | ✅ 数据不出本机 | 🟡 有联网更新 | ✅ 无 INTERNET |
| 原始通知保存 | ✅ debug_notification 表 | 🔴 | 🟡 塞进 note 前 80 字 |
| 异常日志 | ✅ | 🟡 | 🟡 |
| Parser 失败处理 | 🟡（记类型，0.2.1） | 🟡（Toast 提示） | 🔴（静默 return null） |
| 未知通知处理 | 🟡（可选全量采集） | 🔴 | 🔴 |

## 3.1 最重要的差距

1. **AutoLedger 在「诚实性」上领先，两项目在「覆盖广度」上领先。** 这是设计取舍不同，不是谁更好。
2. **AutoLedger 缺的是渠道数量**（只有微信一个包名），**两项目缺的是数据可信度**（分类当事实、去重静默吞）。
3. **三家都没有**官方账单导入与自动对账 —— 这是唯一的共同空位。
4. **`[N条]` 三家都没解决** —— 只有 SmartLedger 做了「可能被折叠」的启发式，且有结构性漏账。
5. **两项目都 `version=1`、无 Migration、无 unique 索引** —— AutoLedger 已经踩过并解决的坑，它们还在坑里。

---

# 4. 三项目自动记账完整链路

## 4.1 SmartLedger

```
NotificationListenerService (service/PaymentNotificationListener.kt)
        ↓ onNotificationPosted(sbn)
ListenerStatus.markAliveFromNotification()          ← 自愈「假断开」
        ↓
Notification 标准化
  extractNotificationText(extras)                    ← 6 路：TEXT / BIG_TEXT / TEXT_LINES /
                                                       SUB_TEXT+SUMMARY_TEXT / INFO_TEXT / EXTRA_MESSAGES
                                                       addIfNew() 互含去重，保留更长者
  + tickerText 追加
        ↓
normalizeNotificationText()                          ← 剥 [N条] 四种括号 + 全角转半角 + ￥/＄→¥
        ↓
来源识别 isMonitoredPackage() / isBankPackage()       ← MONITORED_PACKAGES(10) + BANK_PACKAGES(22)
                                                       + BANK_PACKAGE_HINTS(18 包名片段)
        ↓
聚合处理 enrichPaymentTextFromGroup(sbn)              ← activeNotifications 两级匹配
  第一轮 sameGroup（groupKey 或 notification.group 相等）
  第二轮 recent（同包 |postTime 差| ≤ 300s）
  pickFrom() 取第一条 looksLikeLedgerChild() 的子通知   ⚠ 只取一条
        ↓
噪声过滤 isCreditProductPayment / isPromotionalOrNonPayment /
          hasBankLedgerSignal / hasStrongPaymentSignal
        ↓
Parser (service/NotificationParser.kt)
  parse(title, content, packageName) → ParsedPayment
  { amount: Double, merchant: String?, paymentMethod, notificationKey,
    type: "expense"|"income", confidence: HIGH|UNCERTAIN, uncertainReason, rawSnippet }
        ↓
聚合通知 [N条] 处理（见第 7 章）
        ↓
去重 DedupHelper.findDuplicate(dao, amountCents, type, merchant, paymentMethod, postTime)
  三档窗：merchant 互含 120s / 同渠道且双方无商户 10s / 其余 60s
  命中 → mergeIfDuplicate() **静默合并**（更新 paymentMethod / merchant）
        ↓
置信度 / 待确认 shouldAskConfirm(parsed)
  UNCERTAIN → PendingConfirmStore.put()（纯内存）→ NotificationStyle.notifyNeedsConfirm()
              → ConfirmPaymentActivity（可改 收支类型/金额/商户）
  HIGH      → saveAutoTransaction()
        ↓
分类 SmartCategorizer.categorize(merchant, paymentMethod, note, categories, type)
  0) merchantOverrideMap[merchant] → 1) 9 组关键词 → 2) paymentMethodHints → 3) 「其他」
        ↓
Repository → Room (data/db/AppDatabase.kt, version=1)
  Transaction{ amount: Double, type, categoryId(FK SET_NULL), merchant, paymentMethod,
               note, source, notificationKey, transactionTime, createdAt }
        ↓
UI (ui/home / ui/statistics / ui/record / ui/budget / ui/home/SearchScreen)
        ↓
统计 TransactionDao SQL SUM(amount) → Flow<Double>
```

## 4.2 Seamless

```
NotificationListenerService (notification/PaymentNotificationListenerService.kt)
        ↓ onNotificationPosted(sbn)
Notification 标准化                                  ← 只取 extras["android.title"] + ["android.text"]
                                                       ⚠ 不看 bigText / textLines / Messages
        ↓
来源识别 when(packageName)                           ← 只认 com.eg.android.AlipayGphone / com.tencent.mm
                                                       其余 return null
        ↓
Parser (notification/NotificationParser.kt)
  parse(packageName, title, text, timestampMs) → TransactionEntity?
  金额 AMOUNT_REGEX_SYMBOL [¥￥]\s*数字 优先，否则 …\s*元；find() 只取第一个
  方向 INCOME 关键词 → EXPENSE 关键词 → 「向 X 付款」→ **默认 EXPENSE**
  商户 7 条 MERCHANT_PATTERNS 顺序试，长度 2..40 且非纯数字
  ⚠ 无 confidence、无 failure reason、无 NeedsReview
        ↓
聚合通知 [N条]                                       🔴 **完全不处理**
        ↓
去重 TransactionRepository.insertIfNotDuplicate(tx, windowMs = 60_000)
  dao.findRecentSameAmount(source, amountCents, timestamp±60s)
  ⚠ 只比 source + amountCents，**不含 type / merchant**
  命中 → **静默 return null 跳过**
        ↓
置信度 / 待确认                                      🔴 **无**
        ↓
分类 CategoryClassifier.classify(merchant, full)
  10 组顺序敏感关键词，首中即返，否则 OTHER
  ⚠ 结果**直接当事实**写入 category
        ↓
Repository (Hilt @Singleton TransactionRepository)
        ↓
Room (data/local/BookkeepingDatabase.kt, version=1)
  TransactionEntity{ amountCents: Long, type, category, merchant, note, source, account, timestamp }
        ↓
UI (ui/screen/transactions / stats / budget / settings)
        ↓
统计 SUM(amountCents) → Flow<Long>                    ✅ 整数求和正确

旁路：SmsBroadcastReceiver → SmsParser（银行短信，「不确定则跳过」）
旁路：AccessibilityCaptureService → AccessibilityExtractor（⚠ 违反 AutoLedger 硬约束）
```

## 4.3 AutoLedger（当前真实状态）

```
NotificationListenerService (notification/WeChatNotificationListenerService.kt)
        ↓ onNotificationPosted(sbn)
Notification 标准化 (NotificationExtractor)
  提取 title / text / subText / bigText / template / textLines / 完整 extras
  逐键异常保护；extras 快照限 40 条、单值 300 字符
  → NotificationData{ packageName, notificationKey, notificationId, postTime, … }（与框架解耦）
        ↓
来源识别 PAYMENT_SOURCE_PACKAGES                       ✅ 允许列表（当前只有 com.tencent.mm）
        ↓
处理管线 (notification/NotificationProcessor.kt)       ← 0.2.1 新增，原文与记账各自 try/catch 保护
        ↓
Parser (PaymentNotificationParser)
  NotificationData → TransactionCandidate?
  只识别已确认的一种格式：title=微信支付 / text=[N条]微信支付: 已支付¥X.XX
  识别不了一律返回 null；**不猜未知格式**
  金额 BigDecimal；**商户名恒为 null**（实测通知里没有）
        ↓
聚合通知 [N条]                                       🟡 只剥离前缀；**N 的语义未确认**
        ↓
去重 fingerprint = SHA-256(packageName + notificationKey + postTime + amount + rawNotificationText)
  Room **唯一索引** index_transactions_fingerprint
        ↓
置信度 / 待确认 五态：未分类 / 推测 / 规则推测 / 已确认 / 旧版待复核
        ↓
分类 TransactionClassifier + category_rules 表
  优先级：用户教过的规则（金额+时段）> 内置启发式 > 不给建议
  **只有用户明确勾选「学习」才写规则**；清除分类不写规则；确认不回溯改历史
        ↓
Repository → Room (version=4，v1→v4 迁移链已实测通过)
  transactions{ …, amount: 字符串(BigDecimal), fingerprint UNIQUE, userConfirmed, … }
  category_rules{ amountText, timeBucket → category }
  debug_notification{ 通知原文，上限 300 条 }
        ↓
UI (首页 / 账单 / 统计 / 设置)
        ↓
统计 在 Kotlin 里用 BigDecimal 累加（**禁止 SQL SUM**，列是 TEXT）
```

## 4.4 三者架构差异

| 维度 | SmartLedger | Seamless | AutoLedger |
|---|---|---|---|
| Parser 组织 | **单文件巨型** `NotificationParser.kt`（约 520 行，全部渠道正则堆一起） | 双文件 `NotificationParser` + `SmsParser` | 单文件 `PaymentNotificationParser` |
| Parser 输入 | `(title, content, packageName): String` | `(packageName, title?, text?, timestampMs)` | **`NotificationData`（与框架解耦）** ✅ |
| Parser 输出 | `ParsedPayment` data class | **`TransactionEntity`（直接是 Room 实体）** ⚠ | `TransactionCandidate?` ✅ |
| 是否依赖 Android 类型 | 否（但 Listener 里内联大量解析） | 否 | **否** ✅ |
| 失败表示 | `null` + Toast | `null`（静默） | `null` + 调试日志记类型 |
| confidence | 解析期 HIGH/UNCERTAIN，**不落库** | **无** | **落库五态** ✅ |
| 去重层 | 应用层时间窗 | 应用层时间窗 | **DB 唯一索引** ✅ |
| 分类输入 | 商户 + 备注 | 商户 + **通知全文** | **金额 + 时段** |
| 学习 | 隐式、不可查、不可删 | 无 | **显式勾选、可查、可删** ✅ |
| 金额 | `Double` ❌ | `Long` 分（有截断 bug） | **BigDecimal 字符串** ✅ |
| 依赖注入 | 手写 `SmartLedgerApp` + `AppDatabase.getInstance` | **Hilt** | 手写容器 |

**AutoLedger 应该向哪边演进**：见第 8 章的 `NotificationNormalizer + ParserRegistry` 方案。

---

# 5. SmartLedger 深度分析

## 5.1 核心文件地图

| 文件 | 职责 | 规模感 |
|---|---|---|
| `service/PaymentNotificationListener.kt` | 监听 + 文本提取 + 聚合补全 + 过滤 + 落库编排 | **巨石**，约 570 行，职责过多 |
| `service/NotificationParser.kt` | 全渠道正则表 + 判定函数 + parse() | 约 520 行 |
| `service/DedupHelper.kt` | 去重与合并 | 小而关键 |
| `service/PendingConfirmStore.kt` | 待确认暂存（纯内存） | 小，且**是弱点** |
| `service/SmartCategorizer.kt` | 分类 | 中 |
| `service/ListenerStatus.kt` | 监听状态机 + 重连 + 强恢复 | **质量最高的一块** |
| `util/ListenerWatchdog.kt` | AlarmManager 25min 链式狗 + `ListenerWakeReceiver` | 好 |
| `util/ListenerRebindScheduler.kt` | WorkManager 15min 巡检 | 好 |
| `service/KeepAliveService.kt` | 前台服务 + 12s/120s 双速自愈 | 好 |
| `service/PackageReplacedReceiver.kt` | 覆盖安装后提示重授权 | 好 |
| `util/CsvImporter.kt` / `CsvExporter.kt` / `BackupStorage.kt` / `AutoBackupScheduler.kt` | 导入导出备份 | 可用但静默 |
| `util/UpdateChecker.kt` | GitHub Releases 检查更新 + 下载 APK + 断点续传 | 技术好，**但不该抄** |
| `ConfirmPaymentActivity.kt` | 待确认弹窗 | 交互设计好 |

## 5.2 做得好的地方

1. **`ListenerStatus` 的状态设计**（详见第 12 章）——本轮最高价值的可借鉴代码。
2. **`extractNotificationText()` 六路提取 + `addIfNew()` 互含去重**：
   新文本与已有条目有包含关系时保留更长者，避免同一段内容重复拼接导致正则错位。
3. **`normalizeNotificationText()` 的归一化**：剥 `[2条]` / `［10条］` 全角 / `【10条】` / `(10条)` /
   裸 `11条微信支付`，**全角数字转半角**（`１６.００` → `16.00`），`￥` 与 `＄` 统一为 `¥`，压缩空白。
4. **噪声词表 `isPromotionalOrNonPayment()`** 覆盖营销/额度/物流/验证码/余额提醒/签到，
   并配正则 `每天\d+元`、`\d+元请你`、`\d+元干饭` —— 源码注释点名是微信企业号「每天5元干饭」这种真实噪声。
5. **`hasStrongPaymentSignal()` 的原则**：「不能仅因出现『微信支付』+『元』就放行」，必须带确认动词。
   `wechatExpensePatterns` 里**已移除** `支付X元 / 支出X元 / 消费X元`，注释「易被公众号营销命中」。
6. **`isCreditProductPayment()`**：白条/花呗/借呗/金条/信用购/任性付/分期乐支付**不记账**，
   但若文本出现储蓄卡/借记卡/信用卡/尾号卡/银行字样则放行 —— 边界处理细致。
7. **`CurrencyUtil.toCents()` 用 `roundToLong()`**，注释写明 `(19.99 * 100).toLong() == 1998` 的失败案例。
8. **`Category` 独立表 + 外键 `SET_NULL`**：分类可改名/删除不破坏账单。

## 5.3 做得不好、AutoLedger 不该学的地方

1. **`PaymentNotificationListener` 巨石类**：监听、文本提取、聚合、过滤、解析调用、去重、分类、
   落库、发通知、Toast 全在一个文件里。**不可测**——本轮确认其无任何单元测试。
2. **`pickFrom()` 只取一条子通知**（结构性漏账，见第 7 章）。
3. **同包 5 分钟任意子通知回退**：`abs(sbn.postTime - it.postTime) <= 300_000L` 的同包过滤后直接挑第一条，
   **可能把别的交易的金额安到这笔上**。误记金额比漏账更糟。
4. **`DedupHelper` 静默合并**：命中即 `update()` 改写已有记录的 paymentMethod/merchant，**不提示、不标记**。
5. **`PendingConfirmStore` 纯内存 `ConcurrentHashMap`，上限 20 条**，`ConfirmPaymentActivity` 已有
   「确认信息已失效」分支 —— 作者自己知道会失效。**进程被杀即全部丢失。**
6. **确认后仍走 `DedupHelper`**：用户刚确认的账可能被并进旧账，等于否定用户的确认动作。
7. **金额 `Double` + SQL `SUM(amount)` → `Flow<Double>`**（双重浮点风险）。
8. **无条件 `Log.d` 打印金额/商户/通知正文**（PII 落 logcat）。
9. **`merchantOverrideMap` 用非线程安全的 `mutableMapOf`**。
10. **`version=1`、`exportSchema=false`、无 Migration、无 unique 索引**。
11. **`forceReconnect()` / `checkAndRecoverIfNeeded()` 里 `Thread.sleep()`**，靠睡眠等系统消化。
12. **`UpdateChecker` + `REQUEST_INSTALL_PACKAGES` + `INTERNET`**：技术上断点续传写得不错，
    但与 AutoLedger 的隐私承诺冲突。

## 5.4 README 与源码不一致 / 宣称未确认

- README 写「当前版本 v1.0.24」，`build.gradle.kts` 实为 **1.0.28 / versionCode 29**。
- README 称「聚合通知补全：系统折叠成「[N条]」摘要时，从同组子通知补全金额（付款码、银行动账等）」——
  **源码有对应实现，但只取一条子通知**，README 未说明这个限制。
- README 称「智能去重：跨渠道同笔交易合并，避免微信 + 银行双通知记两笔」——
  **源码是静默合并**，README 未说明会误杀同额连续消费（源码注释自己承认了）。
- **「是否曾修复微信付款码/聚合通知漏账」无法确认**：参考目录是源码包，**无 `.git`**，无历史可考。

---

# 6. Seamless 深度分析

## 6.1 核心文件地图

| 文件 | 职责 |
|---|---|
| `notification/PaymentNotificationListenerService.kt` | 监听，极简（约 70 行） |
| `notification/NotificationParser.kt` | 支付宝 + 微信通知解析 |
| `notification/SmsParser.kt` | 银行短信解析（15+ 银行） |
| `notification/CategoryClassifier.kt` | 10 组顺序敏感关键词分类 |
| `notification/KeepAliveService.kt` | 前台服务占位 |
| `notification/accessibility/*`（7 个文件） | **无障碍采集（违反 AutoLedger 硬约束）** |
| `data/repository/TransactionRepository.kt` | 含 ±60s 去重 |
| `data/local/entity/TransactionEntity.kt` | 唯一一张表 |

## 6.2 做得好的地方

1. **`amountCents: Long` + `SUM(amountCents)` 整数求和** —— 思路正确（实现有 bug，见下）。
2. **`SmsParser` 的设计原则：「不能确定收支方向的短信跳过」** —— 比 `NotificationParser` 正确。
3. **`SmsParser.BANK_NAMES` 用 `LinkedHashMap` 且长名在前**，注释「避免『工行』命中前『工商银行』没匹配上」。
4. **金额正则强制带「元」**（`(?:人民币)?\s*(数字)\s*元`）—— 避免误匹配日期数字。
5. **`BuildConfig.DEBUG` 日志门控**：release 不打印通知正文（PII）。**SmartLedger 没做，这点 Seamless 更好。**
6. **保活默认关闭、用户主动开启** —— 最少骚扰。
7. **保活通知低打扰形态**：`IMPORTANCE_LOW` + `setShowBadge(false)` + `setShowWhen(false)` + `CATEGORY_SERVICE`。
8. **`NotificationParser` 文件头如实记录样本来源与两条局限**（微信扫码收款 2020 后不发系统通知；
   支付宝转账入账通知不含金额）—— **诚实标注边界，值得学习**。
9. **Hilt + Repository + Flow 分层干净**，比 SmartLedger 的巨石 Listener 清晰。

## 6.3 做得不好、AutoLedger 不该学的地方

1. **`(amountYuan * 100).toLong()` 浮点截断**：`amountYuan` 是 `Double`，
   `0.29 * 100 = 28.999…` → `toLong()` = **28 分**。经典错误。SmartLedger 用 `roundToLong()` 避开了。
2. **`parseCore()` 方向未知时默认 `EXPENSE`** —— 静默猜。与同项目 `SmsParser` 的「不确定则跳过」**自相矛盾**。
3. **`CategoryClassifier` 结果直接当事实写入 `category`** —— 无推测/已确认之分。
4. **`insert` 用 `OnConflictStrategy.REPLACE`** —— SQLite 语义 DELETE+INSERT，加外键后会级联删除。
5. **去重只比 `source + amountCents`，±60s 对称窗，不含 `type`** ——
   同一来源 60 秒内一笔支出 ¥10 + 一笔收入 ¥10 **必然被判重复**。
6. **完全不处理聚合通知**、不看 bigText/textLines/Messages —— 只读 `android.text`，信息利用不足。
7. **Parser 直接返回 `TransactionEntity`** —— 解析层与持久层耦合，无法单独测解析、无法表达「待确认」。
8. **无 unique 索引、`version=1`、`exportSchema=false`、无 Migration**。
9. **`note = "[自动抓取] " + full.take(80)` 把原文塞进备注** —— 污染用户备注字段。
10. **无障碍采集读取微信/支付宝 UI 树**（DEBUG 下还 `dumpTree()` 打印整棵树）—— **硬约束禁止**。
11. **逐行 `catch (_: Exception) {}` 静默吞异常**（AccessibilityExtractor 路径）。

---

# 7. 微信 `[N条]` 聚合通知专项分析（核心章节）

## 7.1 调查 17 问对照表

| # | 调查项 | SmartLedger | Seamless |
|---|---|---|---|
| 1 | 是否专门识别 `[N条]` | **是** `looksLikeGroupedSummary()` | **否** |
| 2 | N 被理解为什么 | **不理解为任何计数语义**，只是「可能被折叠」的弱信号 | 不适用 |
| 3 | 是否认为是未读消息数 | **否**（全源码无「未读」概念） | 否 |
| 4 | 是否属于 Notification Group | **部分**：`FLAG_GROUP_SUMMARY` 为主，正则兜底 | 否 |
| 5 | 是否调 `getActiveNotifications()` | **是**（`enrichPaymentTextFromGroup()`） | **否** |
| 6 | 是否检查 `groupKey` | **是**（`sbn.groupKey` 与 `child.groupKey` 比较） | 否 |
| 7 | `notificationKey` | **是**，但只用于排除自身（`it.key != sbn.key`） | 否 |
| 8 | `postTime` | **是**（子通知倒序、补全后用子通知 postTime、5 分钟回退窗） | 仅传给 parse |
| 9 | 是否遍历同组通知 | **是** | 否 |
| 10 | 是否遍历子通知 | **是**，且显式排除 `FLAG_GROUP_SUMMARY` | 否 |
| 11 | 是否缓存历史通知 | **否**（只读当前 activeNotifications 快照） | 否 |
| 12 | 是否延迟等待通知完整 | **否**（同步完成，无延迟、无二次回调） | 否 |
| 13 | 是否二次查询 activeNotifications | **否**（每次事件一次） | 否 |
| 14 | 是否区分 summary / child | **是** | 否 |
| 15 | 是否防 summary+child 重复记账 | **部分**：靠 DedupHelper 时间窗静默合并 | 不适用 |
| 16 | 是否曾修复付款码/聚合漏账 | **未确认**（无 git 历史；README 宣称，源码有实现但有取一条限制） | 否 |
| 17 | 是否存在专门 Group Resolver | **否**（内联在 Listener 里） | 否 |

## 7.2 SmartLedger 的完整处理链还原

```
onNotificationPosted(sbn)
  ├ extractNotificationText(extras)   6 路取文本 + addIfNew() 互含去重（保留更长）
  ├ tickerText 追加进 content
  ├ normalizeNotificationText()       剥 [N条] 四种括号 + 全角转半角 + ￥/＄→¥ + 压缩空白
  ├ isGroupSummary = (flags and FLAG_GROUP_SUMMARY != 0)
  ├ looksGrouped = isGroupSummary || looksLikeGroupedSummary(text)
  │                 正则：[[［【(（]?\d+条[]］】)）]? | 共\d+条 | \d+条新(消息|通知|提醒)
  ├ needGroupEnrich = 监控包名 && looksGrouped
  │                   && !hasPayableAmountSignal(text)     ← 正文已有金额就不补全
  │                   && !hasBankLedgerSignal(text)
  ├ [若 needGroupEnrich] enrichPaymentTextFromGroup(sbn)
  │    ├ activeNotifications
  │    ├ children = 同包 && key!=自身 && 非GROUP_SUMMARY，按 postTime 倒序
  │    ├ 第一轮 sameGroup: groupKey 相等 || notification.group 相等 → pickFrom()
  │    ├ 第二轮 recent: |postTime 差| ≤ 300s（同包 5 分钟）      → pickFrom()
  │    └ pickFrom() 循环内第一个 looksLikeLedgerChild() 即 return  ⚠ 只取一条
  │       命中则用 child 的 title / content / postTime 覆盖
  ├ [若 isGroupSummary] 闸门：须监控包名 && (looksLikeLedgerChild 或 含已支付/付款/动账)，否则 skip
  └ 之后：噪声过滤 → parse() → 待确认/落库
```

`normalizeNotificationText()` 的剥离规则（三行正则）：
1. `[[［【]\d+条[]］】]` —— 成对方括号（含全角）
2. `[（(]\d+条[）)]` —— 圆括号
3. `(?<!\d)\d+条(?=微信支付|支付宝|已支付|付款)` —— 裸前缀（如 `11条微信支付`）

## 7.3 四条关键结论

**结论 1：SmartLedger 的补全只取一条子通知 —— 结构性漏账。**
`pickFrom()` 的 `for (child in list) { … return … }` 第一个命中即返回。
若 `[N条]` 真聚合 N 笔，**最多记 1 笔**，其余 N-1 笔静默漏记。全源码无拆成 N 笔的机制。

**结论 2：对 AutoLedger 的真实样本，SmartLedger 的补全根本不会触发。**
`[11条]微信支付: 已支付¥9.00` → 归一化 → `微信支付: 已支付¥9.00`
→ `hasPayableAmountSignal()` 中 `已支付\s*[￥¥]\s*[\d.]+` **命中** → `needGroupEnrich=false`
→ **直接记 ¥9.00 一笔**，不追问另外 10 条。
**参考项目的方案在 AutoLedger 的真实场景下退化成了「照抄摘要金额」。**

**结论 3：SmartLedger 刻意回避了 N 的语义。**
它既不认为 N 是未读数，也不认为是交易聚合数，只当「可能被折叠」的弱信号。**这是回避，不是解决。**

**结论 4：`[N条]` 语义在两项目源码里都没有答案。**
**不要指望参考项目替 AutoLedger 回答这个问题。仍需真实样本。**

## 7.4 一个新发现的 AutoLedger 采集盲区

AutoLedger 采集版**没有记录 `notification.flags`**，
因此无法判断那条真实样本是否含 `FLAG_GROUP_SUMMARY`（0x200）。
`groupKey` / `notification.group` / `key` 同样没记。
**建议补进采集字段清单**（这是取证动作，不是改解析逻辑）。

## 7.5 该方案是否适合 AutoLedger？

**部分适合。** 应**独立重新实现**（【A】）如下：

**第一层（现在就做，不依赖 N 的语义）—— 取证与归一化**
- 剥离 `[N条]` 前缀，**同时把 N 值存下来**（`aggregatedCount: Int?`）
- 记录 `flags`、`FLAG_GROUP_SUMMARY` 位、`groupKey`、`notification.group`、`key`、`id`、`postTime`
- 全角转半角、`￥`/`＄` → `¥`
- **这一步零风险**，且为后续判定留证据。比猜语义安全得多。

**第二层（需真机证实后再做）—— 组内子通知枚举**
- 调 `activeNotifications`，取**同 groupKey 的全部非 summary 子通知**
- **遍历全部**，每个符合条件的子通知各生成一笔候选（**不是只取一条**）
- 每笔带 `sourceChildKey`，便于与子通知自身的 `onNotificationPosted` 事件去重
- **不要做「同包 5 分钟任意子通知」回退** —— 会安错金额

**第三层（明确不做）**
- 不做 disable/enable 组件翻转、不做悬浮窗确认、不把推测当事实

## 7.6 仍需真实样本才能回答

1. `[N条]` 的 N 是未读数还是交易聚合数？**连续做两笔支付**即可区分（看 N 是否跳变）。
2. 清空微信支付会话未读后付款，通知是否变成不带前缀的同样内容？
3. 那条真实通知的 `flags` 是否含 `FLAG_GROUP_SUMMARY`？（采集盲区，需补字段重采）
4. `notificationId` 在多笔支付间是否恒定？（决定去重能否用 id）
5. 微信是否会**更新**同一通知（`onNotificationPosted` 同 key 二次回调）？

---

# 8. Parser 架构比较

## 8.1 现状对照

| 维度 | SmartLedger | Seamless | AutoLedger |
|---|---|---|---|
| 一渠道一 Parser？ | **否** —— 一个 `NotificationParser` 装全部渠道 | **否** —— `NotificationParser`(支付宝+微信) + `SmsParser`(银行) | 是（但只有微信） |
| 规则堆在 Service？ | **是** —— Listener 里也有关键词/包名/过滤规则 | 否 | 否 |
| 依赖 Android Notification？ | 否（Listener 解完才给 Parser） | 否 | **否**（`NotificationData` 解耦）✅ |
| 先转自己的模型？ | 🟡 半（Listener 内联） | **否**（直接出 Room 实体） | **是** ✅ |
| Parser 输入 | `(title, content, packageName)` | `(packageName, title?, text?, timestampMs)` | `NotificationData` |
| Parser 输出 | `ParsedPayment` | **`TransactionEntity`** ⚠ | `TransactionCandidate?` |
| 失败表示 | `null` | `null` | `null` |
| 有 confidence？ | 解析期有（HIGH/UNCERTAIN），不落库 | **无** | **落库五态** ✅ |
| 有 failure reason？ | 🟡 `uncertainReason`（仅 UNCERTAIN 时） | **无** | 🟡 有调试日志类型 |
| 有 NeedsReview？ | 🟡 UNCERTAIN → 弹窗 | **无** | ✅「旧版待复核」 |
| 加一个渠道改几个文件？ | 1 个（`NotificationParser` 加正则表）+ Listener 加包名 | 1–2 个 | **需改 Listener + Parser + 允许列表**（3 处）⚠ |

## 8.2 建议架构（本轮不改代码）

AutoLedger 应从

```
WeChatNotificationListenerService → PaymentNotificationParser
```

演进为

```
NotificationListenerService
        ↓
NotificationNormalizer          ← 归一化 + 聚合标记（与渠道无关）
  输入 StatusBarNotification
  输出 NormalizedNotification {
      packageName, key, id, postTime,
      flags, isGroupSummary, groupKey, notificationGroup,
      title, body, bigText, textLines[], ticker, subText, template,
      rawExtras: Map<String,String>,
      aggregatedCount: Int?,      ← 剥离 [N条] 得到的 N
      normalizedText              ← 全角转半角 + ￥→¥ + 压缩空白
  }
        ↓
GroupResolver（独立类，可单测）
  输入 NormalizedNotification
  输出 GroupResolution { kind: SINGLE | SUMMARY_ONLY | SUMMARY_WITH_CHILDREN,
                         children: List<NormalizedNotification> }
  ⚠ 遍历**全部**子通知，不是取一条
        ↓
ParserRegistry
  fun resolve(pkg: String): PaymentParser?
        ↓
PaymentParser (interface)       ← 一渠道一个实现
  fun parse(n: NormalizedNotification): ParseResult
  WeChatParser / AlipayParser / BankAppParser / (SmsParser 独立通道)
        ↓
ParseResult (sealed class)
  Success{ amount: BigDecimal, type, merchant: String?, occurredAt, confidence, rawRef }
  NeedsReview{ partial, confidence, reason }
  Ignore{ reason }              ← 明确的营销/验证码/信贷
  Unknown{ reason }             ← 来源在允许列表但格式不认识
        ↓
DedupPipeline（分层，见第 9 章）
        ↓
TransactionRepository / Room
```

**这样改的收益**
1. **加一个渠道只改 1 个文件**（新增 `AlipayParser`）+ 允许列表加一行。
2. `GroupResolver` **可独立单测**（现在聚合逻辑埋在 Listener 里，完全不可测）。
3. `ParseResult.sealed` 让「忽略 / 待确认 / 未知」成为**一等公民**，而不是散落的 `return null`。
4. `NormalizedNotification` 保留 `rawExtras` 与 `flags`，消除本轮发现的采集盲区。

**注意**：这是**架构演进方向**，不是当前任务。**真机验收完成前不做**（见第 25 章）。

---

# 9. 去重机制比较

## 9.1 三家实现对照

| 维度 | AutoLedger | SmartLedger | Seamless |
|---|---|---|---|
| 层级 | **DB 唯一索引** | 应用层查询 | 应用层查询 |
| 匹配字段 | packageName + notificationKey + postTime + amount + rawText | amountCents + type + merchant + paymentMethod + time | **source + amountCents** |
| 时间窗 | **无**（纯指纹） | 10s / 60s / 120s 三档 | **±60s 对称** |
| 命中动作 | 静默不入账（索引拒绝） | **静默合并**（改写已有记录） | **静默跳过** |
| 用户可见？ | 🟡 调试日志有「重复」 | **否** | **否** |
| 算法 | SHA-256 | 精确匹配 | 精确匹配 |

## 9.2 三种场景的风险评估

| 场景 | SmartLedger | Seamless | AutoLedger |
|---|---|---|---|
| 1 完全相同通知重投 | ✅ 60s 内合并 | ✅ | ✅ **指纹拒** |
| 2 Listener 重复回调 | ✅ | ✅ | ✅ |
| 3 微信更新同一通知 | 🟡 视金额是否变 | 🟡 | 🔴 **会记两笔**（postTime 变 → 指纹变）⚠ |
| 4 聚合摘要 + 子通知 | 🟡 60s 内合并 | 🔴 | 🔴 **可能记两笔** |
| 5 App 重启后重复 | 🟡 时间窗内有效 | 🟡 | 🟡 指纹仍有效 |
| 6 同金额连续真实消费 | ❌ **误杀**（10–120s 内合并） | ❌ **误杀**（60s） | ✅ **正确记两笔** |
| 7 微信通知 + 银行通知 | ✅ 合并为一笔 | ❌ 不合并（source 不同） | 🔴 记两笔 |
| 8 支付宝 + 银行 | ✅ | ❌ | 🔴 |
| 9 跨渠道同一笔 | ✅ | ❌ | 🔴 |
| 10 时间近金额同但是两笔 | ❌ **误杀** | ❌ **误杀** | ✅ **正确** |

**结论：AutoLedger 在「不误杀真实账单」上是对的，在「跨渠道合并」上是缺的。**
两参考项目在跨渠道上更全，但**都用静默删除/合并换来的**，代价是场景 6/10 必然误杀。

## 9.3 用户明确反对的算法：Seamless 的「60 秒内同来源同金额」

`TransactionRepository.insertIfNotDuplicate()`：
```kotlin
dao.findRecentSameAmount(source, amountCents,
    windowStartMs = transaction.timestamp - windowMs,   // -60s
    windowEndMs   = transaction.timestamp + windowMs)   // +60s
```
- **只比 `source` + `amountCents`，不含 `type`** → 同来源 60 秒内一笔支出 ¥10 + 一笔收入 ¥10 **必然误判**。
- **±60 秒对称窗** → 时间倒挂的记录也会被吞。
- 正是用户警告的「X 秒内金额相同 = 同一笔」的典型。**禁止照搬。**

SmartLedger 的三档窗更细（同渠道且双方无商户只给 10s），**源码注释自承**：
> 「同渠道、无商户：短窗，防止 30s 内两笔 ¥15 被误并」

**作者知道会误杀，只是把窗口调小了，没有解决。**

## 9.4 AutoLedger 未来多层去重架构（建议）

**第一层：严格指纹去重（现在已有，保留）**
- `fingerprint = SHA-256(packageName + notificationKey + postTime + amount + rawText)`，DB 唯一索引。
- **零误杀**，只拒「字段完全一致」的重复。
- 增强：把 `flags` / `groupKey` / `id` 也纳入，应对微信**更新同一通知**（场景 3）。
  更稳的做法是**用 `key` 做主去重键**（同一 key 的二次回调视为更新而非新交易）。

**第二层：高置信度跨通知关联（新增，只做正向匹配）**
- **只在证据充分时合并**，判据必须同时满足：
  1. 金额完全相同（BigDecimal 比较，非 Double）
  2. 交易类型相同
  3. 时间差 ≤ 阈值（建议 **30 秒**，可配置）
  4. **来源不同**（微信 vs 银行 vs 支付宝）—— 跨渠道才可能是同一笔
  5. **至少一侧有商户名，且两侧商户互相包含**；或两侧都无商户但**有共同的第三方标识**（如同一订单号）
- **不满足第 5 条就绝不合并** —— 因为 AutoLedger 的微信通知无商户名，
  意味着**纯微信同额连续消费永远走不到合并**，这正是想要的（宁可记两笔让用户删，也不静默吞）。
- 命中后**不删除、不合并**，而是建立 **`relatedTransactionId` 关联**，UI 上显示「疑似同一笔」。

**第三层：疑似重复提示（新增，永不静默）**
- 判据放宽（金额同 + 时间差 ≤ 5 分钟 + 同类型），但**只标记不处理**。
- 账单页显示「可能重复」徽标，提供「合并 / 保留两笔」两个按钮，**由用户决定**。
- **绝不静默删除、绝不静默合并。**

**明确禁止**
- ❌ 「X 秒内金额相同 = 同一笔」直接删除或合并
- ❌ 用 Double 比金额
- ❌ 只比金额不比类型
- ❌ 命中后改写已有记录（SmartLedger 的 `mergeIfDuplicate`）

---

# 10. 分类与用户学习比较

## 10.1 十八问对照

| # | 问题 | SmartLedger | Seamless | AutoLedger |
|---|---|---|---|---|
| 1 | 分类依据 | 商户 + 备注关键词 | 商户 + **通知全文** | **金额 + 时段** |
| 2 | merchant keyword | ✅ 9 组 | ✅ 10 组 | 🔴（商户恒 null） |
| 3 | amount | ❌ | ❌ | ✅ |
| 4 | time | ❌ | ❌ | ✅ |
| 5 | weekday | ❌ | ❌ | 🔴（可扩展） |
| 6 | payment source | 🟡 二级 paymentMethodHints | ❌ | 🔴 |
| 7 | historical transaction | 🟡 商户→分类覆盖表 | ❌ | ✅ 用户教的规则 |
| 8 | user rule | 🟡 隐式（改过就存） | ❌ | ✅ 显式 |
| 9 | built-in rule | ✅ 硬编码 | ✅ 硬编码 | ✅ 启发式（高置信度才给） |
| 10 | AI | ❌ | ❌ | ❌ |
| 11 | 分类优先级 | 覆盖 > 关键词 > 支付方式 > 其他 | 规则组顺序，首中即返 | **用户规则 > 内置启发式 > 不给建议** |
| 12 | 改分类后是否学习 | ✅ 自动 | ❌ | 🟡 需勾选 |
| 13 | 自动 / 显式学习 | **自动隐式，无开关** | 不学习 | **显式勾选** ✅ |
| 14 | 学习规则可查看 | ❌ | 不适用 | ✅ |
| 15 | 学习规则可删除 | ❌ **无入口** | 不适用 | ✅ |
| 16 | 自动分类当「正确分类」？ | **是** | **是** | **否** ✅ |
| 17 | 区分推测 / 已确认？ | **否** | **否** | **是（五态）** ✅ |
| 18 | 分类错误如何纠正 | 手动改 → 自动覆盖商户映射 | 手动改当笔，不学习 | 手动改 + 可选学习 |

## 10.2 哪里更成熟

- **SmartLedger 更成熟**：① 四级优先级结构清晰；② 「商户→分类」覆盖表是最朴素有效的个性化；
  ③ 兜底永远返回「其他」，不会返回 null 卡住流程。
- **Seamless 更成熟**：① 规则**顺序敏感**并写明理由（「工资到账」要早于通用「到账」），避免规则打架；
  ② 把**通知全文**喂进分类器 —— 在「通知无商户名」的现实下这是唯一还能工作的输入源。

## 10.3 AutoLedger 当前反而更谨慎、更合理的地方（重要）

1. **推断不伪装成事实** —— 两项目都把自动分类直接当事实落库。AutoLedger 有五态区分。
2. **显式勾选学习** —— SmartLedger 隐式学习（改过就记），且**无法查看、无法删除**，
   用户会被动积累错误规则且不知情。AutoLedger 明确勾选才学，规则可查可删。
3. **AutoLedger 用「金额 + 时段」而非「商户关键词」** —— 这是在「微信通知无商户名」实测事实下的**正确退化**。
   **两项目的分类器都建立在「商户名拿得到」这个前提上，而这个前提已被 AutoLedger 真机证伪。**
   → **本轮最重要判断之一：参考项目的分类器对 AutoLedger 的微信场景基本失效。**
4. **内置启发式只放高置信度条目**（2–3 元→交通；中午且 ≤100 元→餐饮），宁可漏给建议也不给大概率错的分类。
   两项目都是「关键词能匹配就给」，会产出大量错分类。
5. **写入交易时算一次建议，之后不回溯** —— 否则用户新教一条规则历史账目会集体改分类，
   「那不是学习是篡改」（PROJECT_CONTEXT 原话）。

## 10.4 借鉴结论

**可借鉴【A】**：① 四级优先级结构（AutoLedger 原设计已含，保留）；② Seamless 的**顺序敏感规则 + 注明理由**；
③ 「把上下文喂进分类器」的思路（AutoLedger 的上下文应是金额/时段/星期/频率，不是关键词）；
④ 「不要把支付渠道拼进关键词 haystack」的细节；⑤ 兜底永远给「其他/未分类」而不是 null。

**不应借鉴【C】**：① 自动分类当事实落库；② 隐式学习且不可查不可删；③ 非线程安全的 `mutableMapOf` 存规则；
④ 以商户关键词为主判据（对微信场景已证伪）。

---

# 11. 待确认 / 低置信度 / Unknown

## 11.1 三家现状

| 能力 | AutoLedger | SmartLedger | Seamless |
|---|---|---|---|
| 模糊金额 | 🔴 | 🟡 UNCERTAIN | 🔴 |
| 疑似消费 | 🟡「推测」 | 🟡 | 🔴 |
| 低置信度 | ✅ 五态 | 🟡 二值 | 🔴 |
| Pending Transaction | 🟡「旧版待复核」 | ✅ `PendingConfirmStore` | 🔴 |
| Needs Review | ✅ | 🟡 | 🔴 |
| Unknown Notification | 🟡 可选全量采集 | 🔴 | 🔴 |
| Parser Failure | 🟡 记类型 | 🟡 Toast | 🔴 静默 null |
| 金额被截断（如「12...」） | 🔴 不猜 | 🟡 正则有 `35....` 截断容错 | 🔴 |
| 保存原始通知 | ✅ | 🔴 | 🟡 塞 note 前 80 字 |

## 11.2 SmartLedger 的 UNCERTAIN 路径（细节）

- `ParsedPayment.confidence: ParseConfidence`（`HIGH` / `UNCERTAIN`）+ `uncertainReason: String?` + `rawSnippet: String?`。
- `shouldAskConfirm(parsed)`：设置 `confirm_all_auto`（默认关）或 `confirm_uncertain`（默认开）。
- `askUserConfirm()`：`PendingConfirmStore.put()` → 发通知 `notifyNeedsConfirm()` → `startActivity(ConfirmPaymentActivity)`。
  **`startActivity` 用 try/catch 包住**，注释「部分机型后台禁弹 Activity：仍可通过『待确认』通知点开」—— **这个降级做得对**。
- `ConfirmPaymentActivity` 可改 **收支类型 / 金额（正则校验）/ 商户**，展示 `rawSnippet` 通知原文。
  两个按钮「计入账单」「忽略」；**点外部 = 忽略**。
- **弱点**：`PendingConfirmStore` 纯内存、上限 20、进程死即丢（Activity 已有「确认信息已失效」分支）。
  **且确认后仍走 `DedupHelper`，用户刚确认的账可能被静默并进旧账。**

## 11.3 建议：AutoLedger 采用 `ParseResult` sealed class

```kotlin
sealed class ParseResult {
    data class Success(
        val amount: BigDecimal,
        val type: TransactionType,
        val merchant: String?,          // 允许 null；微信场景恒 null
        val occurredAt: Long,
        val confidence: Confidence,     // HIGH / MEDIUM / LOW
        val reason: String,             // 可解释：为什么是这个结果
        val rawNotificationId: Long,    // 指向 debug_notification
        val source: String
    ) : ParseResult()

    data class NeedsReview(
        val amount: BigDecimal?,        // 可能只是「12...」截断
        val type: TransactionType?,
        val merchant: String?,
        val confidence: Confidence,
        val reason: String,             // 「金额被截断」「收支方向不明」
        val rawNotificationId: Long,
        val source: String
    ) : ParseResult()

    data class Ignore(
        val reason: String              // 「营销噪声」「验证码」「信贷支付」
    ) : ParseResult()

    data class Unknown(
        val reason: String,             // 「来源在允许列表但格式不认识」
        val rawNotificationId: Long
    ) : ParseResult()
}
```

**行为约定（对应用户原则「推断不能伪装成事实」）**
- `Success(HIGH)` → 直接入账，但**仍标记来源与 confidence**，不冒充人工确认
- `Success(MEDIUM/LOW)` → 入账但标「推测」
- `NeedsReview` → **落 Room 的待确认表**（不是内存！），App 内列表展示，不发系统通知骚扰
- `Ignore` → 只记一条计数/日志，不入账
- `Unknown` → **保存样本**，供后续 Parser 升级（对应第 24 章创新方向 5）
- **永不猜金额**（金额截断就是 `NeedsReview`，不是猜「12」）
- **永不默认 EXPENSE**（Seamless 的错误做法）；方向不明 → `NeedsReview(type = null)`

---

# 12. 后台存活与国产 ROM

## 12.1 SmartLedger：五层保活（本轮最高价值的可借鉴集合）

```
第 1 层 KeepAliveService（前台服务 START_STICKY，FOREGROUND_SERVICE_TYPE_SPECIAL_USE）
        Handler 自调度 tickRecover()：未连 12s / 已连或未授权 120s
第 2 层 ListenerRebindScheduler（WorkManager PeriodicWork 15 分钟）
第 3 层 ListenerWatchdog（AlarmManager setAndAllowWhileIdle，25 分钟，链式自安排）
第 4 层 ListenerWakeReceiver（BOOT_COMPLETED / LOCKED_BOOT_COMPLETED / USER_PRESENT / NLS_WATCHDOG）
第 5 层 PackageReplacedReceiver（MY_PACKAGE_REPLACED）
```

**`ListenerStatus` 的关键设计（最值得抄）**
1. **「设置里已勾选」与「binder 是否真正连着」严格分开**，两个独立状态。
2. `isConnected()` **只信任本进程 `AtomicBoolean`，否则一律 false**。注释原文：
   > 「进程被杀后 prefs 可能仍为 true，但 binder 已断 —— 此时不能仅凭 prefs 显示『正在自动记录』，否则会出现假运行。」
   **这正是 AutoLedger OPPO 真机「只有连接事件、没有通知」现象需要的判别思路。**
3. `markAliveFromNotification()`：**收到任意通知即证明链路活着**，自愈「假断开」文案。
4. `displayState()` 三态：`NEED_PERMISSION` / `CONNECTED` / `RECOVERING`，
   **只有 binder 确认后才显示「正在自动记录」，避免假阳性**。
5. `requestRebind(force)`：先 `ensureComponentEnabled()`（组件被误 disable 时恢复），
   再 `NotificationListenerService.requestRebind(cn)`。**不 disable/enable 组件**。
6. `forceReconnect()` **是最后手段**：DISABLED → sleep 400ms → ENABLED → sleep 200ms → requestRebind，
   **全局限流默认 30 分钟一次**。注释：
   > 「频繁 toggle 组件会在部分机型上导致监听永久失效。」
7. `checkAppUpdated()` / `MY_PACKAGE_REPLACED`：**「安装/覆盖更新后，系统会撤销通知使用权，
   应用无法静默恢复，必须用户重新打开一次」**（Android 平台硬限制）。
8. **最小骚扰**：权限失效只打应用内提示标，不发系统通知；
   只有 `failStreak >= 10`（约 2 分钟）才发**一条**，连上后取消。
9. **已连接时不做周期性 requestRebind** —— 注释：「部分机型会把正常连接拆掉后无法自愈」。反直觉但正确。
10. `isEnabledInSettings()`：API 27+ 优先 `isNotificationListenerAccessGranted(cn)`，
    回退解析 `enabled_notification_listeners` 且**核对到具体组件名三种写法**（比 Seamless 的 `startsWith(pkg/)` 严格）。

**升级策略（`tickRecover()`）**：未授权→120s；已连→120s；未连→`failStreak++` + `requestRebind(force)` + 12s；
`failStreak==3`（约 36s）或 `>3 && %10==0` → 后台线程 `forceReconnect`；`>=10` → 发一条提醒。

## 12.2 Seamless

- 只有一个**纯占位** `KeepAliveService`（注释：「它只是『占位』，让系统认为 app 处于活跃状态」），
  `START_STICKY` + `FOREGROUND_SERVICE_TYPE_DATA_SYNC`。
- **完全没有重连 / requestRebind / 巡检**。
- **默认关闭、用户主动开启**；通知 `setOngoing(true)`（划不掉）但 `IMPORTANCE_LOW` + 无角标 + 不显示时间。
- README 称「内置小米/华为/OPPO/vivo/三星/原生 6 家系统的具体设置路径」→ **是设置页引导文案，不是代码适配**。
  （本轮**未逐行核对**该文案，记为 ❓。）

## 12.3 国产 ROM 适配的真实情况

**SmartLedger 源码里没有任何 MIUI / EMUI / ColorOS / OriginOS / HarmonyOS 分支代码**
（grep `MIUI|HyperOS|EMUI|ColorOS|OriginOS|Harmony|Build.MANUFACTURER` 在保活代码零命中）。
它的「国产 ROM 适配」= **通用策略**（AlarmManager 兜底 + WorkManager 巡检 + 前台服务 + 限流强恢复），
**不是按厂商分叉**。这一点值得 AutoLedger 记取：**不要为了「适配 ROM」去写厂商分支**。

## 12.4 「最小权限 + 最少骚扰」保活方案（给 AutoLedger）

**必要（应做）**
1. `onListenerDisconnected` → 延迟 `requestRebind(cn)`（1.5s + 6s 两次，SmartLedger 的做法）。
2. `MY_PACKAGE_REPLACED` → 提示用户重新授权（**平台硬限制，不提示就是静默失效**）。
3. **进程内 binder 连接态** + `markAliveFromNotification()` 自愈。
4. **一套**低频巡检：先只用 **WorkManager 15–30 分钟**。
5. 三态诚实展示 + **应用内**提示（不发系统通知骚扰）。
6. 常驻通知若要做，**默认关闭、用户主动开启**（学 Seamless），且用
   `IMPORTANCE_LOW` + 无角标 + 不显示时间。

**过度（暂不做，除非真机证实需要）**
1. disable/enable 组件翻转式强恢复。
2. AlarmManager + WorkManager **双定时叠加**（等真机证明 WorkManager 被推迟再加 AlarmManager）。
3. 强制前台服务常驻不可关。
4. 开机自启 + 解锁自启 + 定时狗三路 Receiver 齐上。
5. `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（请求忽略电池优化）。
6. 国产 ROM 白名单引导可做**文案**，但**不要为它申请任何新权限**。

**AutoLedger 当前硬约束**：只用官方 `NotificationListenerService`、不 Hook、不读微信私有库、
不用无障碍、数据仅本机、不申请无关权限。上述方案**完全在约束内**。

---

# 13. 商户来源

**总原则：不能因为 UI 有 merchant 字段就认定「微信通知提供商户名」。**
AutoLedger **真机实测**：扫商户码付款的通知**没有商户名**。以下只列源码确认的提取位置。

## 13.1 微信

| 来源 | SmartLedger | Seamless | AutoLedger 实测 |
|---|---|---|---|
| `EXTRA_TITLE` | 只当标题，不作商户 | 拼进 haystack | title = 「微信支付」（**不是商户**） |
| `EXTRA_TEXT` | 正则 `向(.+?)付款` | `向\s*(?!你\|您)(\S+?)\s*付款` | text = `[N条]微信支付: 已支付¥9.00`（**无商户**） |
| `bigText` / `textLines` | ✅ 会提取 | ❌ 不看 | 实测**全空** |
| `extras` 自定义键 | 未见使用 | 未见使用 | 实测**无微信自定义键** |
| 结论 | **依赖「向 X 付款」句式** | 同左 | **实测通知里没有商户名** |

SmartLedger `merchantPatterns` 共 13 条，与微信相关的只有：
`向(.+?)付款`、`商户[:：]\s*(.+?)`、`收款方[:：]\s*(.+?)`、`来自(.+?)`、`退款至(.+?)`。
Seamless `MERCHANT_PATTERNS` 共 7 条，微信相关：`向\s*(?!你\|您)(\S+?)\s*付款`、`收到\s*(\S+?)\s*的转账`、`来自(...)`、`转账给(...)`。

**关键判断**：两项目都假设微信通知会写「向 麦当劳 付款 12.30 元」这种句式。
Seamless 文件头注释还写明样本「调研自 v2ex / AutoAccountingOrg issues / CFANZ + 用户实测」—— **二手调研**。
**AutoLedger 的真机样本（扫商户码付款）证明该句式在支付场景下不存在。**
→ **两项目的微信商户提取对 AutoLedger 的场景大概率失效。禁止照搬。**

## 13.2 支付宝

- SmartLedger：`在(.+?)消费`、`于(.+?)消费`、`支出\((?:消费)?(?:抖音支付-\|网银在线-\|财付通-\|支付宝-\|微信支付-\|云闪付-)?(.+?)\)`、`消费\((.+?)\)`。
- Seamless：`付款成功￥3.00 (AB)湖北武汉黄陂汉口北服装城美宜佳` 这种**金额后跟商户**的句式，
  用正则 `[¥￥][0-9.]+\s*[-—]?\s*(\S{2,})` 兜（**高风险**：金额后面跟什么都能被当商户）。
- **均未被 AutoLedger 真机验证**。记为未确认。

## 13.3 银行

- SmartLedger：`支出\((?:消费)?(?:抖音支付-|网银在线-|财付通-|支付宝-|微信支付-|云闪付-)?(.+?)\)` ——
  **工行动账括号里的内容当商户**（源码注释：「工行：支出(消费抖音支付-商户名)」）。
- Seamless：`SmsParser` **不提商户**，只提银行名 + 卡尾号。
- 均未被 AutoLedger 验证。

## 13.4 导入

- SmartLedger `CsvImporter`：CSV 第 6 列 `商户`，空则 `null`。
- Seamless：**无导入**。

## 13.5 用户补录

- SmartLedger：`ConfirmPaymentActivity` 的「商户（可选）」输入框 `take(40)`；账单编辑可改。
- Seamless：`AddTransactionDialog` 手动记账可填。
- AutoLedger：账单页已支持金额/商户编辑 ✅。

## 13.6 结论

| 渠道 | 商户可靠性 |
|---|---|
| 微信（AutoLedger 实测场景） | **无** —— 通知里就没有 |
| 支付宝 | 未确认（两项目正则存在，未经真机验证） |
| 银行 App | 未确认（工行括号式，未经验证） |
| 导入 | 可靠（用户数据） |
| 用户补录 | 可靠 |

**推论**：AutoLedger 的「金额 + 时段」分类是**约束内的正确选择**，
而「官方账单导入」是**唯一能补上商户名的合法途径**（PROJECT_CONTEXT 第 4 节已分析过）。

---

# 14. 收入 / 支出 / 退款 / 转账

| 维度 | SmartLedger | Seamless | AutoLedger |
|---|---|---|---|
| 交易类型枚举 | `type: String` "expense"/"income" | `TransactionType{EXPENSE, INCOME}` | 仅支出 |
| amount 正负 | **恒正**，用 type 区分 | **恒正**（amountCents: Long），用 type 区分 | 恒正 |
| 退款如何表示 | **并入 income**（`INCOME_KEYWORDS` 含「退款」「退回」） | **并入 INCOME** | 🔴 无 |
| 退款关联原交易 | **无** | **无** | — |
| 转账如何表示 | 🔴 无独立类型（关键词表有「转出/转入」） | 🟡 `TransactionCategory.TRANSFER` **只是分类**，type 仍是 EXPENSE/INCOME | — |
| 转账是否参与支出统计 | 会（若 type=expense） | 会 | — |
| Parser 如何判断 | INCOME_KEYWORDS(18) / EXPENSE_KEYWORDS(14) 关键词表 | INCOME(12)/EXPENSE(11) + `向 X 付款` 正则 + **默认 EXPENSE** | 只认「已支付」 |
| UI 如何显示 | FilterChip 支出/收入切换 | 支出/收入切换 | 只有支出 |
| 统计如何计算 | `SUM(amount) WHERE type='expense'/'income'` | `SUM(amountCents) WHERE type='EXPENSE'/'INCOME'` | BigDecimal 累加 |

**SmartLedger 的一处好细节**：注释明写
> 「勿把『动账』单独当作支出词：工行『动账通知…收入(工资)』会误判成支出。」

**两家共有的设计缺陷**：**退款与转账都不是一等交易类型**。
- 退款被并入收入 → 统计上「支出减少」和「收到退款」混在一起，对账时说不清。
- 转账（自己转自己，如微信零钱→银行卡）被算成支出或收入 → **双向虚增**。

## 14.1 AutoLedger 未来扩展方案

**数据模型**（新增 `transactionType`，不要复用现有 `type`）
```kotlin
enum class TransactionKind { EXPENSE, INCOME, REFUND, TRANSFER_OUT, TRANSFER_IN }
```
- `amount` **始终存正数**（BigDecimal 字符串），方向由 `kind` 表达。**不要用正负号表示方向。**
- `REFUND` 新增 `originalTransactionId: Long?` —— 退款可关联原交易（两项目都没有，是差异化点）。
- `TRANSFER_OUT` / `TRANSFER_IN` **成对出现**，用 `transferPairId: String?` 关联；
  统计时**从收入/支出中剔除**，单列「转账」。

**统计口径**（必须显式，不要默认）
```
本月真实支出 = sum(EXPENSE) - sum(REFUND)
本月真实收入 = sum(INCOME)
本月转账     = sum(TRANSFER_OUT) = sum(TRANSFER_IN)   ← 不计入收支
```
UI 上**必须把「退款冲减」和「转账」单独显示**，不能混进支出大类。

**Parser 侧**
- 微信/支付宝的退款关键词：`退款`、`退回`、`退款成功`、`退款到账` —— 但**必须排除「提现」**
  （SmartLedger 的 `hasStrongPaymentSignal` 里已有 `!text.contains("提现")` 的排除，值得抄）。
- 转账识别优先看「转入/转出/转账给/收到 X 的转账」，**与消费区分**。
- **方向不明 → `NeedsReview`，不默认 EXPENSE**（Seamless 的错误做法）。

**优先级**：放在 Parser 模块化之后做（见第 25 章 0.5 阶段），因为没有模块化就加四种类型会让巨石更巨。

---

# 15. 官方账单导入与自动对账

## 15.1 调查结论：**两个参考项目都没有**

全仓 `grep -rni "对账|账单导入|微信账单|支付宝账单|reconcile|bill.*import"` **零命中**。

- **SmartLedger 的 `CsvImporter` 只认自己导出的 CSV 格式**
  （`日期,时间,类型,金额,分类,商户,支付方式,备注,来源` 9 列），
  **不是微信/支付宝官方账单格式**（那两者的列名、编码、语义完全不同）。
- **Seamless 完全没有导入功能**（全项目无 Importer 类）。
- 两家都**无自动对账**。

## 15.2 SmartLedger 导入导出的技术细节（可借鉴部分）

**导出 `CsvExporter`**：写 **UTF-8 BOM（`\uFEFF`）** + 固定表头 9 列。可按月/按区间。

**导入 `CsvImporter`**：
- 3 个入口：按文件名从备份目录 / 从 `BackupStorage.Entry` / **从 SAF Uri**。
- `removePrefix("\uFEFF")` 去 BOM；首行含「日期」或「金额」当表头跳过。
- `parseCsvLine()` **手写引号状态机**（`"` 翻转 `inQuotes`）处理字段内逗号。
- 时间由 `yyyy-MM-dd` + `HH:mm:ss` 拼 `Calendar`。
- **导入去重**：`getByTimeRangeOnce(dateTime±1000)` **±1 秒**窗内比
  `amountCents` + `type` + `merchant` **字符串完全相同**。
- 分类映射 `"$typeEn:$categoryName"`，找不到回退 `"$typeEn:其他"`。

**备份 `BackupStorage`**：优先写 **MediaStore `Download/SmartLedger`**（`IS_PENDING` 两阶段提交），
失败回退 Documents/Downloads/应用私有目录。注释「**卸载后仍可扫描恢复**」。同名先删旧。
**`AutoBackupScheduler`**：WorkManager **每 7 天**，`setRequiresBatteryNotLow(true)`。

**但导入路径有严重问题【C】**：
- 静默跳过重复行（`if (already) return@forEach`）
- 逐行 `catch (_: Exception) {}` **静默吞异常**
- 时间解析失败**静默回退 `System.currentTimeMillis()`** —— 会把历史账记成「刚刚」
- **不返回任何导入报告**（用户不知道跳过了几行、错了几行）

## 15.3 创新方向评估：实时通知 + 官方账单导入 + 自动对账

**方案**：通知负责**实时性**，官方账单负责**准确性**。导入微信/支付宝官方账单 CSV 后自动匹配：
```
官方账单 126 笔 ──匹配──> AutoLedger 124 笔
              ├ 匹配成功 122
              ├ 官方有、本地无  → 漏记 4（可一键补录，带真实商户名）
              ├ 本地有、官方无  → 疑似重复 2（由用户确认）
              └ 都有但字段不符  → 金额/时间异常（标红）
```

| 维度 | 评估 |
|---|---|
| **技术可行性** | **高**。微信/支付宝官方账单是用户自己导出的 CSV/Excel，列结构稳定、含**商户名与交易单号**。解析是纯本地文件解析。 |
| **用户价值** | **很高**。一举解决三个悬而未决的问题：① 补上**商户名**（通知里没有）② 发现**漏记**（含 `[N条]` 丢的那几笔）③ 发现**重复**。 |
| **实现复杂度** | **中**。难点在两个渠道的列格式差异与编码（微信账单 CSV 带 BOM、有表头说明行、金额带 `¥`）。比 Parser 模块化简单。 |
| **隐私影响** | **可控且是加分项**。文件由用户主动选择（SAF），**只在本机解析，不上传**。比无障碍读屏、比 Hook 微信都干净得多。可在隐私中心显示「本次导入读取了 N 行」。 |
| **是否值得做** | **值得，且建议作为 AutoLedger 的核心差异化**。 |

**风险与对策**
1. **官方账单格式可能变** → 解析器按列名映射（不是按列序号），列缺失时明确报错不猜。
2. **账单有延迟**（当天不一定出得来）→ 定位为「定期校准」，不承诺实时。
3. **匹配算法可能误配**（同额同商户短时间两笔）→ **只标记为「疑似」，由用户确认**，不自动改账。
   匹配必须用**交易单号优先**（官方账单有），无单号才退化到 金额+时间+商户。
4. **可能和用户原则冲突？** 不冲突 —— 这是**用户主动导入自己的数据**，
   与「不读微信私有数据库」完全不同。但需在 UI 明确「导入的文件不会上传」。

**这是本轮发现的唯一「没人占坑 + 高价值 + 隐私干净」的方向。**

---

# 16. Room 与数据模型

## 16.1 十五问对照

| # | 项 | AutoLedger | SmartLedger | Seamless |
|---|---|---|---|---|
| 1 | amount 存法 | **BigDecimal→字符串** ✅ | **Double** ❌ | Long 分（有截断 bug） |
| 2 | 是否 Double/Float | 否 ✅ | **是** | 否 |
| 3 | 时间类型 | `occurredAt` | `transactionTime` + `createdAt` | `timestamp` |
| 4 | merchant nullable | nullable ✅ | `String?` | `String = ""` |
| 5 | source | 有 | `source` auto/manual | `source` 枚举 5 值 |
| 6 | category | 规则表 | `categoryId: Long?` **FK** | `category: String` |
| 7 | transaction type | 支出 | `type: String` | `type: String` |
| 8 | raw notification | **有独立表** ✅ | **无** | 塞 `note` 前 80 字 |
| 9 | confidence | **有（五态）** ✅ | 解析期二值，不落库 | **无** |
| 10 | unique index | **有 fingerprint** ✅ | **无** | **无** |
| 11 | migrations | **有 v1→v4** ✅ | **无**（version=1） | **无**（version=1） |
| 12 | soft delete | 无 | 无 | 无 |
| 13 | update | 有 | `@Update` | `@Update` |
| 14 | foreign key | 无 | **有**（→Category SET_NULL；→Budget CASCADE） | 无 |
| 15 | cross-source association | 无 | **无**（靠时间窗合并） | 无 |

## 16.2 各自的实体

**SmartLedger**（4 张表，version=1，`exportSchema=false`）
```
transactions{ id, amount: Double, type, categoryId(FK SET_NULL), merchant?, paymentMethod?,
              note?, source, notificationKey?, transactionTime, createdAt }
             indices: categoryId / transactionTime / notificationKey   ← 全非 unique
categories{ id, name, icon, color: Long, type, sortOrder, isDefault }
budgets{ id, yearMonth, totalIncomeTarget: Double?, totalExpenseLimit: Double? }
category_budgets{ id, budgetId(FK CASCADE), categoryId(FK CASCADE), amountLimit: Double }
```
默认分类 15 条在 `DatabaseCallback.onCreate` 协程灌入。
`TransactionDao.getByNotificationKey()` **存在但 DedupHelper 从未调用**。
**汇总走 SQL `SUM(amount)` → `Flow<Double>`**（双重浮点风险）。

**Seamless**（1 张表，version=1，`exportSchema=false`）
```
transactions{ id, amountCents: Long, type, category, merchant="", note="", source,
              account?, timestamp }
             无索引、无唯一约束、无外键
```
`insert` 用 `OnConflictStrategy.REPLACE`（⚠ DELETE+INSERT 语义）。
汇总 `SUM(amountCents)` → `Flow<Long>` ✅ 整数求和正确。

**AutoLedger**（3 张表，version=4，迁移链已实测通过）
```
transactions{ …, amount: 字符串(BigDecimal), fingerprint UNIQUE, userConfirmed, … }
category_rules{ amountText, timeBucket → category }
debug_notification{ 通知原文，上限 300 条，fingerprint 唯一 }
```

## 16.3 借鉴结论

**可借鉴【A】**
1. Seamless 的**整数求和**思路（AutoLedger 保持 BigDecimal + Kotlin 累加更安全，**不为此改 schema**）。
2. SmartLedger `CurrencyUtil.toCents()` 的 `roundToLong()` 防截断意识（注释写明 `19.99*100==1998`）。
3. SmartLedger **`Category` 独立表 + 外键** —— 分类可改名/删除不破坏账单。
   AutoLedger 现为内联字符串，**改名会割裂历史数据**。值得后续版本考虑。
4. SmartLedger **`budgets` / `category_budgets`** 的预算建模（若 AutoLedger 要做预算，可直接参考结构，但金额须改 BigDecimal）。

**不应借鉴【C】**
1. `amount: Double`（SmartLedger）。
2. SQL `SUM(amount)` → `Flow<Double>`（SmartLedger）。
3. `OnConflictStrategy.REPLACE`（Seamless）。
4. **无 unique 索引**（两项目）—— 去重全靠应用层时间窗，进程并发/重启边界会漏。AutoLedger 的 fingerprint 唯一索引是对的。
5. **`exportSchema=false` 且无 Migration**（两项目）—— 都踩在 AutoLedger 已解决的坑上。
6. 外键 `SET_NULL` 的静默降级（删分类 → 账单变未分类）—— 若采用必须在 UI 显式提示。

---

# 17. 隐私和权限

## 17.1 权限对比（AndroidManifest 实读）

| 权限 | AutoLedger | SmartLedger | Seamless | 判定 |
|---|---|---|---|---|
| INTERNET | ❌ | ✅ | ❌ | AutoLedger 原则：**不要** |
| BIND_NOTIFICATION_LISTENER_SERVICE | ✅ | ✅ | ✅ | 唯一采集通道 ✅ |
| BIND_ACCESSIBILITY_SERVICE | ❌ | ❌ | ✅ | **硬约束禁止** |
| SYSTEM_ALERT_WINDOW | ❌ | ✅ | ❌ | **不要**（待确认用 App 内列表即可） |
| RECEIVE_SMS / READ_SMS | ❌ | ✅ | ❌ / ✅ | 当前**不要** |
| FOREGROUND_SERVICE(+type) | ❌ | +SPECIAL_USE | +DATA_SYNC | 待定 |
| POST_NOTIFICATIONS | ❌ | ✅ | ✅ | 待定（若做常驻通知才要） |
| RECEIVE_BOOT_COMPLETED | ❌ | ✅ | ❌ | 待定 |
| REQUEST_IGNORE_BATTERY_OPTIMIZATIONS | ❌ | ✅ | ❌ | **过度保活，不要** |
| REQUEST_INSTALL_PACKAGES | ❌ | ✅ | ❌ | **不要**（自更新） |

## 17.2 行为对照

| 行为 | AutoLedger | SmartLedger | Seamless |
|---|---|---|---|
| 是否联网 | **否** | **是**（GitHub Releases API + 下载 APK） | **否** |
| 是否上传通知 | **否** | **否**（只 GET，不带本地数据） | **否** |
| 云同步 / 数据统计 SDK | **无** | **无** | **无** |
| 保存原始通知 | ✅ 本地 Room，上限 300 条 | 🔴 | 🟡 塞 note 前 80 字 |
| 日志脱敏 | 🟡 | ❌ **无条件 Log.d 打印金额/商户/正文** | ✅ **`BuildConfig.DEBUG` 门控** |
| 读 SMS | 否 | 是 | 是 |
| 用无障碍 | 否 | 否 | **是（读微信/支付宝 UI 树）** |
| Hook / Shizuku / 读其他 App 私有数据 | **否** | 否 | 否 |

## 17.3 与 AutoLedger 硬约束的符合性

**符合 AutoLedger 设计**
- Seamless **无 INTERNET**、**无云同步**、**日志 DEBUG 门控**、**保活默认关闭**。
- SmartLedger 的 `UpdateChecker` **不上传任何本地数据**（只发 `Accept` 与 `User-Agent: SmartLedger-Android` 两个头）——
  **不是数据外泄**，但仍然要 INTERNET 权限。

**不符合 AutoLedger 设计**
1. **Seamless 的无障碍采集**（`notification/accessibility/*` 7 个文件）
   —— `onAccessibilityEvent()` → `rootInActiveWindow` → `root.refresh()` → **`dumpTree()` 打印整棵 UI 树** →
   `extractor.extract(root, event)` 读界面文本抽金额。
   限制在 `com.tencent.mm` + `com.eg.android.AlipayGphone`，默认关闭需用户手动勾选 —— **但这仍是读取微信界面内容**。
   **【C】硬约束禁止，一行都不得借鉴。**
2. **SmartLedger 的 `INTERNET` + `REQUEST_INSTALL_PACKAGES` 自更新**（【C】）。
3. **SmartLedger 的 `SYSTEM_ALERT_WINDOW` 悬浮窗确认**（`FloatingWindowService`）—— 
   AutoLedger 做「待确认」**不需要悬浮窗**，用 App 内待确认列表即可，避免多要 `SYSTEM_ALERT_WINDOW`（【C】）。
4. **SmartLedger 的 `READ_SMS` / `RECEIVE_SMS`** —— 与「不申请与核心功能无关的权限」冲突（银行短信是**附加**渠道）。
   若将来要支持银行渠道，需**用户显式开启**并单独说明，不能默认要。
5. **SmartLedger 无条件 `Log.d` 打印 PII**（【C】）。**Seamless 的 `BuildConfig.DEBUG` 门控应抄**。

## 17.4 一条必须澄清的误解

`NotificationListenerService` 的 `BIND_NOTIFICATION_LISTENER_SERVICE`
**不是 `uses-permission`**（Seamless Manifest 注释写对了：「通知监听不需要 uses-permission，
是通过 BIND_NOTIFICATION_LISTENER_SERVICE 在 Service 上声明」）。
SmartLedger 的 Manifest 里写了 `tools:ignore="ProtectedPermissions"` 的 `uses-permission`，
**属于无效声明**（无害，但不必要）。AutoLedger 不必照抄。

---

# 18. 代码质量比较

| 维度 | AutoLedger | SmartLedger | Seamless |
|---|---|---|---|
| 架构清晰度 | ✅ 好（MVVM + Repository + 解耦的 NotificationData） | ❌ **巨石 Listener（约 570 行）** | ✅ 好（Hilt + Repository + Flow） |
| Parser 可扩展性 | 🟡 单文件但接口清晰 | ❌ 单文件 520 行全渠道正则堆一起 | 🟡 双文件但返回 Room 实体 |
| NotificationListener 设计 | ✅ 职责单一 | ❌ 监听+提取+聚合+过滤+落库全在里面 | ✅ 极简（但功能也少） |
| Room | ✅ v4 + 迁移链实测 | ❌ version=1 无迁移 | ❌ version=1 无迁移 |
| Repository | ✅ | 🟡 | ✅ |
| Flow / Coroutine | ✅ | 🟡 | ✅ |
| 并发安全 | ✅ | ❌ `mutableMapOf` 存规则；多处 `Thread.sleep` | 🟡 |
| 错误处理 | ✅ 0.2.1 起逐段保护 | 🟡 零散 try/catch | ❌ 大量 `catch (_: Exception) {}` |
| 日志 | ✅ 有调试日志表 | ❌ 无条件打印 PII | ✅ **DEBUG 门控**（最好的一处） |
| 单元测试 | ✅ **51 个 JVM 测试 + 独立 androidTest** | ❌ **无任何测试** | ❌ 只有模板 ExampleUnitTest |
| Migration | ✅ v1→v4 实测通过 | ❌ 无 | ❌ 无 |
| ViewModel | ✅ | 🟡 | ✅ |
| Compose | ✅ | ✅ | ✅ |
| 生命周期 | ✅ | 🟡 | ✅ |
| 权限 | ✅ **最小** | ❌ 面过大 | 🟡 含无障碍 |
| 隐私 | ✅ | 🟡 | 🟡（无网但读 UI） |
| 可维护性 | ✅ | ❌ | ✅ |
| 可读性 | ✅ 注释讲**为什么** | 🟡 注释有但混杂 | ✅ 注释极好（讲设计原则与局限） |

## 18.1 结论

**不要默认「成熟项目代码一定比 AutoLedger 好」。本轮的实际情况是：**

- **SmartLedger 功能最广，代码质量最差**：巨石 Listener、无测试、Double 金额、无迁移、无唯一索引、
  PII 落日志、靠 `Thread.sleep` 等系统。**它的价值在「踩过的坑」和「保活状态机」，不在代码组织。**
- **Seamless 代码最干净，功能边界最诚实**：注释明写局限、日志有门控、分层清楚。
  但**实现有实质 bug**（金额截断、REPLACE、去重不含 type、方向默认 EXPENSE），且**项目内自相矛盾**
  （`SmsParser` 不确定则跳过 vs `NotificationParser` 默认 EXPENSE）。
- **AutoLedger 在数据正确性、可测试性、迁移、隐私上全面领先**；
  落后在**渠道覆盖、统计/预算/搜索/导入导出等外围功能**。

**特别表扬两处参考项目的注释文化**（值得 AutoLedger 学习的不是代码，是写注释的方式）：
- Seamless `NotificationParser` 文件头**如实记录样本来源与两条局限**。
- SmartLedger `DedupHelper` 注释**自承会误杀**、`ListenerStatus` 注释**写明 Android 平台硬限制**。
  AutoLedger 的 `PROJECT_CONTEXT.md` 已经是这个水平，继续保持。

---

# 19. 值得借鉴的具体代码点（22 项）

> 每项含：来源 / 文件 / 类·函数 / 解决的问题 / 核心思路 / AutoLedger 现状 / 建议 / IP / 优先级 / 难度 / 依赖样本。
> 优先级：P0 当前高优先 · P1 下一阶段 · P2 中期 · P3 可选增强。

**01 · SmartLedger · `service/ListenerStatus.kt` · `isConnected()` / `isBinderConnected()`**
解决问题：进程被杀后 prefs 仍显示「已连接」，UI 假运行。
思路：**「设置已勾选」与「binder 真连着」是两个状态**；`isConnected()` **只信任本进程 `AtomicBoolean`，否则一律 false**。
注释：「不能仅凭 prefs 显示『正在自动记录』，否则会出现假运行。」
AutoLedger 现状：0.2.1 已不把授权状态直接宣称为正在接收，但**没有进程内 binder 状态位**。
建议：加 `AtomicBoolean`，`onListenerConnected`/`onNotificationPosted` 置位。
【A】· **P0** · 难度低 · 不依赖样本

**02 · SmartLedger · `service/ListenerStatus.kt` · `markAliveFromNotification()`**
解决问题：链路其实通着，却显示「正在重新连接」（假断开文案）。
思路：**收到任意通知即证明 binder 已通**，主动置位并取消「监听已断开」提醒。
AutoLedger 现状：无。建议：`onNotificationPosted` 入口加等价逻辑，**成本极低收益高**。
【A】· **P0** · 低 · 否

**03 · SmartLedger · `service/ListenerStatus.kt` · `displayState()`**
解决问题：两态会把「授权了但没连上」谎报成「正在记录」。
思路：三态 `NEED_PERMISSION` / `CONNECTED` / `RECOVERING`，**只有 binder 确认后才显示「正在自动记录」**。
AutoLedger 现状：「已授权 / 未授权」二态。建议：改三态（对 OPPO 未记账自查尤其有用）。
【A】· **P0** · 低 · 否

**04 · SmartLedger · `service/ListenerStatus.kt` · `requestRebind()` + `ensureComponentEnabled()`**
解决问题：binder 断开后无法自动恢复。
思路：**首选 `NotificationListenerService.requestRebind(ComponentName)`**；调用前 `ensureComponentEnabled()`
把被误 disable 的组件恢复；**不做 disable/enable 翻转**。
AutoLedger 现状：无 requestRebind。建议：`onListenerDisconnected` → 延迟 1.5s / 6s 各 rebind 一次。
【A】· **P0** · 低 · 否

**05 · SmartLedger · `service/ListenerStatus.kt` + `service/KeepAliveService.kt` · `forceReconnect()` + `tickRecover()`**
解决问题：rebind 无效时的最后手段，以及**避免频繁操作把好连接弄断**。
思路：forceReconnect = DISABLED → sleep 400 → ENABLED → sleep 200 → requestRebind，**限流 30 分钟**；
升级策略 `failStreak`（3 次约 36s 才升级、10 次约 2 分钟才发一条提醒）；
**已连接时不做周期性 rebind**（注释：会把正常连接拆掉后无法自愈）。
AutoLedger 现状：无任何重连机制。建议：抄「升级 + 限流 + 已连接不动」三条；`Thread.sleep` 改 `delay()`；
forceReconnect 畟到真机证实不够用再加。
【A】· **P1** · 中 · **是**（需真机证实监听会被杀）

**06 · SmartLedger · `service/PackageReplacedReceiver.kt` + `ListenerStatus.checkAppUpdated()`**
解决问题：**覆盖安装后系统撤销通知使用权，App 静默失效，用户不知道**。
思路：监听 `MY_PACKAGE_REPLACED`，比对 `longVersionCode`，标记需重授权，下次进 App 显式提示。
AutoLedger 现状：无。**0.2.1 覆盖安装到朋友手机后未记账，这可能就是原因之一。**
建议：**P0 直接做** —— Android 平台硬限制，不提示就是静默失效。
【A】· **P0** · 低 · 否

**07 · SmartLedger · `service/NotificationParser.kt` · `looksLikeGroupedSummary()` + `normalizeNotificationText()`**
解决问题：`[N条]` 前缀导致正则失配；全角数字/货币符导致金额解析失败。
思路：识别 `[[［【(（]?\d+条[]］】)）]?` / `共\d+条` / `\d+条新(消息|通知|提醒)`；剥离三种括号形态 + 裸前缀
`(?<!\d)\d+条(?=微信支付|支付宝|已支付|付款)`；**全角数字转半角**、`￥`/`＄` 统一 `¥`、压缩空白。
AutoLedger 现状：0.2.1 已剥前缀（**但没存 N 值**），无全角/货币符归一化。
建议：抄归一化三件事，**额外存 `aggregatedCount: Int?`**（取证需要）。
【A】· **P0** · 低 · 否

**08 · SmartLedger · `service/PaymentNotificationListener.kt` · `extractNotificationText()` + `addIfNew()`**
解决问题：金额/商户可能在 bigText / textLines / MessagingStyle 里，只读 `android.text` 会丢信息。
思路：6 路提取（`EXTRA_TEXT`/`EXTRA_BIG_TEXT`/`EXTRA_TEXT_LINES`/`EXTRA_SUB_TEXT`+`SUMMARY_TEXT`/
`EXTRA_INFO_TEXT`/`EXTRA_MESSAGES`），`addIfNew()` **互含去重保留更长者**，避免重复拼接导致正则错位。
AutoLedger 现状：`NotificationExtractor` **已提取** bigText/textLines/template/extras ✅，**缺互含去重合并**。
建议：补「保留更长者」合并策略。
【A】· **P1** · 低 · 否

**09 · SmartLedger · `service/PaymentNotificationListener.kt` · `enrichPaymentTextFromGroup()` 两级匹配骨架**
解决问题：聚合摘要里没金额，真实金额在同组子通知里。
思路：`activeNotifications` → 过滤「同包 + 非自身 + 非 GROUP_SUMMARY」→
第一轮按 `groupKey`/`notification.group` 匹配同组 → 第二轮回退同包 postTime 差 ≤ 5 分钟。
AutoLedger 现状：完全不做组处理。
建议：**只抄两级匹配骨架**，不抄「只取一条」和「5 分钟回退」。AutoLedger 版必须**遍历全部子通知各生成一笔候选**，
且**不做同包任意回退**（会安错金额，比漏账更糟）。
【A】· **P1** · 高 · **是**

**10 · SmartLedger · `service/PaymentNotificationListener.kt` · `isGroupSummary` 判定 + summary 闸门**
解决问题：误把 summary 当普通通知，或误把其他 App 的 summary 记账。
思路：主判据 `flags and FLAG_GROUP_SUMMARY != 0`，文本正则兜底；summary 仅在「监控包名 &&
（looksLikeLedgerChild 或 含已支付/付款/动账）」时解析。
AutoLedger 现状：**采集版没记 `flags`**，无法判断真实样本是否为 summary。
建议：**先把 `flags`/`FLAG_GROUP_SUMMARY`/`groupKey`/`notification.group` 补进采集字段**（取证动作）。
【A】· **P0**（采集）/ P1（判定） · 低 · 否

**11 · SmartLedger · `service/NotificationParser.kt` · `hasStrongPaymentSignal()`**
解决问题：微信企业号营销「每天5元干饭」被「微信支付 + 元」误判为支付。
思路：**必须带确认动词**（已支付/已付款/成功支付/付款成功/使用【X】支付/向X付款¥/收款¥）；
正则表**主动移除** `支付X元`/`支出X元`/`消费X元`，注释「易被公众号营销命中」。
AutoLedger 现状：关键词闸门是「微信支付 / 支付 / 已支付」任一命中。
建议：收紧为「确认动词」判据。注意真实样本含「已支付」，**新判据不会误滤**（已验证）。
【A】· **P1** · 中 · **是**（需营销噪声样本验证不误杀）

**12 · SmartLedger · `service/NotificationParser.kt` · `isPromotionalOrNonPayment()`**
解决问题：营销/额度/物流/验证码/余额提醒/签到被误记。
思路：噪声词表（约 60 词）+ 正则 `每天\d+元`/`\d+元请你`/`\d+元干饭`；
**前置豁免**：`hasBankLedgerSignal()` 或 `hasStrongPaymentSignal()` 命中则直接放行，不进噪声判定。
AutoLedger 现状：无噪声词表。建议：抄「**先放行真实账务、再判噪声**」的顺序（顺序反了会误杀）。
【A】· **P2** · 中 · **是**

**13 · SmartLedger · `service/NotificationParser.kt` · `isCreditProductPayment()`**
解决问题：白条/花呗/借呗/金条/信用购支付被记账（是信贷，不是新增支出）。
思路：识别 `【】` 内信贷工具名 + `creditProductKeywords`；
**边界豁免**：文本出现 储蓄卡/借记卡/信用卡/银行卡/尾号卡/银行 则放行（真刷卡不算信贷）。
AutoLedger 现状：无。建议：抄思路 + 边界豁免。
【A】· **P2** · 低 · 否

**14 · SmartLedger · `service/NotificationParser.kt` · `hasStrongPaymentSignal()` 的提现排除**
解决问题：「提现」通知带「到账」被误记为收入。
思路：退款/到账判定里 `&& !text.contains("提现") && !text.contains("尚未处理")`。
AutoLedger 现状：无收入支持。建议：做收入/退款时**必须抄这条排除**。
【A】· P2（随收入功能） · 低 · 否

**15 · SmartLedger · `util/CurrencyUtil.kt` · `toCents()` 的 `roundToLong()`**
解决问题：`(19.99 * 100).toLong() == 1998` 浮点截断（Seamless 就踩了）。
思路：用 `roundToLong()` 而非 `toLong()`；`toEditableString()` 经分反向还原再格式化。
AutoLedger 现状：BigDecimal 字符串，**不存在此问题** ✅。
建议：不必改 schema，但把这个失败案例写进 AutoLedger 踩坑记录，作为「为什么禁止 Float/Double」的具体证据。
【A】· P3（文档价值） · 低 · 否

**16 · Seamless · 各文件 `if (BuildConfig.DEBUG) Log.d(...)`**
解决问题：release 把金额/商户/正文打进 logcat（PII 泄漏到系统日志）。
思路：含 PII 的日志 `BuildConfig.DEBUG` 门控；release 只打不含 PII 的摘要
（`Log.i(TAG, "Auto-captured transaction id=$id")`，**不带金额**）。
AutoLedger 现状：调试日志走 Room，logcat 侧是否门控未确认。
建议：**抄**。SmartLedger 无条件 `Log.d` 打 PII 是反面教材。
【A】· **P1** · 低 · 否

**17 · Seamless · `notification/SmsParser.kt` · 文件头设计原则 + `BANK_NAMES` 有序 Map**
解决问题：验证码/广告短信误入库；短银行名抢在长名前命中。
思路：**「不能确定收支方向的短信跳过」**（宁可漏，不猜）；`BANK_NAMES` 用 `LinkedHashMap` **长名在前**
（注释「避免『工行』命中前『工商银行』没匹配上」）；金额正则**强制带「元」**避免误匹配日期。
AutoLedger 现状：解析失败返回 null（不猜）✅，与该原则一致。
建议：抄「长名优先」表组织；把「不确定则跳过」写成 AutoLedger 的**显式原则**（现在是隐含行为）。
【A】· P2 · 低 · 否

**18 · SmartLedger · `ConfirmPaymentActivity.kt` · 确认页 UI + `startActivity` 降级**
解决问题：模糊账单让用户入账前修正，而不是记错再改。
思路：确认页**同时可改 收支类型 / 金额（正则 `^\d{0,9}(\.\d{0,2})?$` 校验）/ 商户**，
并**展示 `rawSnippet` 通知原文**（可解释性）；「计入账单」/「忽略」，点外部 = 忽略；
`startActivity` try/catch，注释「部分机型后台禁弹 Activity：仍可通过『待确认』通知点开」——**降级做得对**。
AutoLedger 现状：账单页可改金额/商户/分类，**入账前无待确认环节**。
建议：抄「确认页展示原文 + 三字段可改 + 后台禁弹降级」；**不抄** `PendingConfirmStore`（纯内存）、
**不抄**确认后仍走静默去重。待确认数据**必须落 Room**。
【A】· **P1** · 中 · 否

**19 · SmartLedger · `util/NotificationStyle.kt` · ID 分段 + 一次性提醒**
解决问题：通知 ID 冲突互相覆盖；重复骚扰。
思路：ID 分段 `1001 悬浮` / `1002 常驻` / `1003 断开` / `2001+transactionId` / `3001+pendingId`；
`notifyListenerDown` 只在持续失败后发一条，`setAutoCancel(true)`，恢复即 `cancel()`。
AutoLedger 现状：通知 ID 管理未确认。建议：抄 ID 分段与「一次性提醒 + 恢复即取消」。
常驻通知若做**默认关**（学 Seamless）。
【A】· P2 · 低 · 否

**20 · SmartLedger · `util/CsvImporter.kt` · BOM 处理 + `parseCsvLine()` 引号状态机**
解决问题：中文 CSV 在 Excel 乱码；字段内含逗号导致列错位。
思路：导出写 `\uFEFF`、导入 `removePrefix("\uFEFF")`；`parseCsvLine()` 遇 `"` 翻转 `inQuotes`，`,` 仅在非引号态分列。
AutoLedger 现状：无导入。建议：做官方账单导入时**必抄**（微信/支付宝账单 CSV 也带 BOM、字段可含逗号）。
**不抄**它的静默跳过/吞异常/时间回退（见第 22 章）。
【A】· P2（随导入） · 低 · 否

**21 · SmartLedger · `util/BackupStorage.kt` + `util/AutoBackupScheduler.kt` · `writeCsv()` / `listBackups()`**
解决问题：备份写应用私有目录，卸载即丢。
思路：优先 **MediaStore `Download/SmartLedger`**（`IS_PENDING` 两阶段提交避免半成品），
失败回退 Documents/Downloads/私有目录；**同名先删旧**；注释「**卸载后仍可扫描恢复**」。
每周 WorkManager + `setRequiresBatteryNotLow(true)`。
AutoLedger 现状：无导出/备份。建议：抄「公共目录 + IS_PENDING + 同名先删旧 + 卸载可恢复」。
【A】· P2 · 中 · 否

**22 · Seamless · `notification/KeepAliveService.kt` · `buildNotification()` + `ensureChannel()`**
解决问题：保活通知打扰用户。
思路：`setOngoing(true)` + `PRIORITY_LOW` + `CATEGORY_SERVICE` + `setShowWhen(false)`，
channel `IMPORTANCE_LOW` + `setShowBadge(false)`；**且默认关闭、用户主动开启**。
AutoLedger 现状：无常驻通知。建议：若做则**默认关**，形态照此 —— 优于 SmartLedger 的自动常驻。
【A】· P2 · 低 · 否

---

# 20. SmartLedger 值得借鉴功能 TOP 10

> 编号仅为方便阅读，不是排名。

| # | 功能 | 解决的问题 | AutoLedger 有吗 | 为什么值得 | 难度 | 依赖样本 | IP | 优先级 |
|---|---|---|---|---|---|---|---|---|
| 1 | **监听状态机 + 假断开自愈** | 进程死/断开后 UI 假运行 | 🟡 部分 | 直接命中 OPPO 未记账问题的排查手段 | 低 | 否 | 【A】 | **P0** |
| 2 | **覆盖安装后提示重授权** | 更新后权限被系统撤销、静默失效 | 🔴 | 可能就是 0.2.1 真机未记账原因之一 | 低 | 否 | 【A】 | **P0** |
| 3 | **`[N条]` 前缀识别 + 文本归一化** | 正则失配、全角/货币符 | 🟡 | 真实样本已确认需要 | 低 | 否 | 【A】 | **P0** |
| 4 | **聚合通知取证字段（flags/groupKey）** | 无法判断 summary，采集盲区 | 🔴 | 判定 `[N条]` 语义的前提 | 低 | 否 | 【A】 | **P0** |
| 5 | **组内子通知补全骨架** | 摘要无金额 | 🔴 | 唯一有此实现的项目 | 高 | **是** | 【A】 | **P1** |
| 6 | **模糊账单确认页（可改 + 展示原文）** | 记错了再改 | 🔴 | 可解释性好，符合「推断不装事实」 | 中 | 否 | 【A】 | **P1** |
| 7 | **支付强信号 + 营销噪声双闸门** | 「每天5元干饭」误记 | 🟡 | 真实噪声场景已被作者踩过 | 中 | **是** | 【A】 | **P1** |
| 8 | **6 路文本提取 + 互含去重** | 信息在 bigText/textLines | 🟡 | AutoLedger 已提取，缺合并策略 | 低 | 否 | 【A】 | **P1** |
| 9 | **CSV 导入导出 + 备份到公共目录** | 数据无法带走/恢复 | 🔴 | 外围能力，卸载可恢复 | 中 | 否 | 【A】 | **P2** |
| 10 | **预算建模（月总 + 分类）** | 无预算 | 🔴 | 结构可直接参考（金额须改 BigDecimal） | 中 | 否 | 【A】 | **P2** |

**附**：`isCreditProductPayment()`（信贷支付不记账）与「提现排除」两条，虽未进 TOP10，但在做收入/退款时**必抄**。

---

# 21. Seamless 值得借鉴功能 TOP 10

> 编号仅为方便阅读，不是排名。

| # | 功能 | 解决的问题 | AutoLedger 有吗 | 为什么值得 | 难度 | 依赖样本 | IP | 优先级 |
|---|---|---|---|---|---|---|---|---|
| 1 | **release 日志 DEBUG 门控** | PII 落 logcat | 🟡 | 隐私承诺的一部分 | 低 | 否 | 【A】 | **P1** |
| 2 | **「不确定则跳过」设计原则** | 静默猜方向/金额 | 🟡 隐含 | 应写成显式原则 | 低 | 否 | 【A】 | **P1** |
| 3 | **整数金额 + SQL 整数求和** | 浮点累加误差 | ✅（BigDecimal） | 思路印证 AutoLedger 正确 | — | 否 | 【A】 | P3 |
| 4 | **规则顺序敏感 + 注明理由** | 规则打架（「工资到账」vs「到账」） | 🟡 | AutoLedger 启发式表应同样标注 | 低 | 否 | 【A】 | **P1** |
| 5 | **把上下文文本喂进分类器** | 只有商户名时失效 | 🟡 | 思路可取（AutoLedger 的上下文应是金额/时段/频率） | 中 | 否 | 【A】 | **P1** |
| 6 | **银行名表长名优先的有序 Map** | 短名抢命中 | 🔴 | 做银行渠道时直接用 | 低 | 否 | 【A】 | P2 |
| 7 | **金额正则强制带「元」** | 误匹配日期数字 | 🟡 | 边界处理经验 | 低 | 否 | 【A】 | P2 |
| 8 | **保活默认关闭 + 低打扰通知形态** | 打扰用户 | 🔴 | 符合「最少骚扰」，优于 SmartLedger | 低 | 否 | 【A】 | P2 |
| 9 | **注释如实记录样本来源与局限** | 后人重复踩坑 | ✅ | 不是代码，是工程文化 | — | 否 | 【A】 | P3 |
| 10 | **Hilt + Repository + Flow 分层** | 依赖混乱 | 🟡 | 结构清晰；但 AutoLedger 无 Hilt 也够用 | 中 | 否 | 【A】 | P3 |

**特别说明**：Seamless 的**无障碍兜底**（第 10 条 README 宣称的「实验性」）**不在借鉴清单内** —— 【C】硬约束禁止。
它唯一的价值是**揭示了一个边界事实**：微信扫码收款 2020 后不发系统通知、支付宝转账入账通知不含金额。
**这两个结论本身值得记录，实现一行都不得借鉴。**

---

# 22. 不建议学习的设计

| # | 设计 | 出处 | 为什么不学 |
|---|---|---|---|
| 1 | **无障碍读取微信/支付宝 UI 树** | Seamless `notification/accessibility/*`（7 文件） | **违反 AutoLedger 硬约束**。DEBUG 下还 `dumpTree()` 打整棵树。【C】 |
| 2 | **`amount: Double`** | SmartLedger `Transaction` | 违反 BigDecimal 硬约束 |
| 3 | **SQL `SUM(amount)` → `Flow<Double>`** | SmartLedger `TransactionDao` | 浮点累加误差 |
| 4 | **`(x * 100).toLong()` 截断** | Seamless `NotificationParser.parseCore` | `0.29*100=28.999…→28 分` |
| 5 | **去重「X 秒内同额 = 同一笔」静默合并/删除** | SmartLedger `DedupHelper`、Seamless `insertIfNotDuplicate` | **必杀真实账单**（同额连续消费）。用户明确反对 |
| 6 | **去重只比 source+amount，不含 type** | Seamless | 同源 60s 内支出 ¥10 + 收入 ¥10 必然误判 |
| 7 | **去重命中改写已有记录** | SmartLedger `mergeIfDuplicate()` | 静默污染数据，用户不知情 |
| 8 | **待确认存纯内存 `ConcurrentHashMap`（上限 20）** | SmartLedger `PendingConfirmStore` | 进程死即丢（Activity 已有「确认信息已失效」分支） |
| 9 | **用户确认后仍走静默去重** | SmartLedger `ConfirmPaymentActivity.saveConfirmed()` | 用户刚确认的账被并进旧账，否定用户动作 |
| 10 | **自动分类直接当事实落库** | 两项目 | 违反「推断不伪装成事实」 |
| 11 | **方向未知默认 EXPENSE** | Seamless `NotificationParser.parseCore` | 静默猜。且与同项目 `SmsParser`「不确定则跳过」**自相矛盾** |
| 12 | **隐式学习且不可查看不可删除** | SmartLedger `SmartCategorizer.saveMerchantCategory` | 用户被动积累错误规则且不知情 |
| 13 | **`OnConflictStrategy.REPLACE`** | Seamless `TransactionDao.insert` | DELETE+INSERT 语义，加外键后级联删除 |
| 14 | **无 unique 索引、`version=1`、`exportSchema=false`、无 Migration** | 两项目 | 都踩在 AutoLedger 已解决的坑上 |
| 15 | **聚组补全只取一条子通知** | SmartLedger `pickFrom()` | 结构性漏账 |
| 16 | **同包 5 分钟任意子通知回退** | SmartLedger `enrichPaymentTextFromGroup()` | **会安错金额**，比漏账更糟 |
| 17 | **`Thread.sleep()` 等系统消化** | SmartLedger `forceReconnect` / `checkAndRecoverIfNeeded` | 脆弱、阻塞调用线程 |
| 18 | **导入静默跳过重复、静默吞异常、时间失败回退 `currentTimeMillis()`** | SmartLedger `CsvImporter` | 静默产生错误数据（历史账记成「刚刚」） |
| 19 | **无条件 `Log.d` 打印 PII** | SmartLedger 多处 | 金额/商户/正文落 logcat |
| 20 | **`INTERNET` + `REQUEST_INSTALL_PACKAGES` 自更新** | SmartLedger `UpdateChecker` | 与「不申请无关权限、数据不出本机」冲突 |
| 21 | **`SYSTEM_ALERT_WINDOW` 悬浮窗确认** | SmartLedger `FloatingWindowService` | 待确认用 App 内列表即可，不必多要悬浮窗权限 |
| 22 | **`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`** | SmartLedger Manifest | 过度保活 |
| 23 | **disable/enable 组件翻转式强恢复** | SmartLedger `forceReconnect()` | 作者自己注释「频繁 toggle 会导致监听永久失效」 |
| 24 | **巨石 NotificationListener（约 570 行）** | SmartLedger `PaymentNotificationListener.kt` | 完全不可测（该项目**零单元测试**） |
| 25 | **Parser 直接返回 Room 实体** | Seamless `NotificationParser.parse()` | 解析层与持久层耦合，无法表达「待确认」 |
| 26 | **把通知原文塞进 `note` 字段** | Seamless `parseCore()` | 污染用户备注 |
| 27 | **非线程安全 `mutableMapOf` 存学习规则** | SmartLedger `merchantOverrideMap` | 并发竞态 |
| 28 | **外键 `SET_NULL` 静默降级** | SmartLedger `Transaction→Category` | 删分类后账单静默变「未分类」，若采用必须 UI 显式提示 |

---

# 23. 知识产权 / License 清单

## 23.1 两项目均适用

| 项 | SmartLedger | Seamless |
|---|---|---|
| License 类型 | **MIT** | **MIT** |
| Copyright | `Copyright (c) 2026 SmartLedger` | `Copyright (c) 2026 Dyki` |
| NOTICE 文件 | **无** | **无** |
| 源码文件头版权声明 | **无** | **无** |
| 允许修改 | ✅ | ✅ |
| 允许再分发 | ✅ | ✅ |
| 允许商业使用 | ✅ | ✅ |
| 专利条款 | **无**（MIT 不含 express patent grant） | **无** |
| 复用须保留 | LICENSE 全文 + Copyright 行 | LICENSE 全文 + Copyright 行 |
| 依赖许可证风险 | 低（AndroidX Apache-2.0 + Room） | 低（+ Hilt Apache-2.0 + Vico MIT） |
| GPL / AGPL / 商业 SDK | **无** | **无** |

**结论**：两项目法律上都可【B】级复用。但按「理解实现 → 按 AutoLedger 架构独立实现」的默认原则，
**本报告全部建议按【A】执行**。禁止通过改变量名 / 改函数名 / 改结构 / AI 重写规避许可证。

## 23.2 分类清单

**【A】（只参考思想/算法/架构，AutoLedger 独立实现）—— 绝大多数**
第 19 章 22 项全部为【A】。含：监听状态机、假断开自愈、requestRebind、覆盖安装提示、
`[N条]` 归一化、组补全骨架、文本 6 路提取、双闸门过滤、确认页交互、CSV BOM/引号状态机、
公共目录备份、保活通知形态、DEBUG 日志门控、有序规则表、整数求和思路等。

**【B】（许可证允许直接复用，须保留来源 + License + Copyright）—— 理论可行，但本轮不建议**
若将来确需直接复用（例如整段搬 `parseCsvLine()` 引号状态机），
必须在 AutoLedger 中保留：
1. 根目录或 `THIRD_PARTY_NOTICES` 中的 **MIT LICENSE 全文**
2. 对应的 **`Copyright (c) 2026 SmartLedger`** 或 **`Copyright (c) 2026 Dyki`** 行
3. 标注来源文件路径

**【C】（不建议直接复用，只研究思路）**
| 项 | 出处 | 原因 |
|---|---|---|
| 无障碍采集全部 7 个文件 | Seamless `notification/accessibility/*` | **违反 AutoLedger 硬约束** |
| `UpdateChecker` + 自更新链路 | SmartLedger `util/UpdateChecker.kt` | 要 INTERNET + REQUEST_INSTALL_PACKAGES |
| `FloatingWindowService` 悬浮窗确认 | SmartLedger | 要 SYSTEM_ALERT_WINDOW |
| `DedupHelper` 静默合并算法 | SmartLedger | 会误杀真实账单 |
| `insertIfNotDuplicate` ±60s 算法 | Seamless | 会误杀真实账单 |
| `PendingConfirmStore` 纯内存暂存 | SmartLedger | 进程死即丢 |
| `amount: Double` 数据模型 | SmartLedger | 违反 BigDecimal 硬约束 |
| `OnConflictStrategy.REPLACE` | Seamless | 破坏数据完整性 |
| 默认 EXPENSE 猜方向 | Seamless | 静默猜 |
| `Thread.sleep` 强恢复 | SmartLedger | 脆弱 |

**注意**：【C】项即便「只是算法」也**只研究思路**。去重算法尤其如此 ——
照搬时间窗必然导致用户明确反对的「静默误删真实账单」。

---

# 24. AutoLedger 可做的创新

> 评估维度：两项目是否已有 / AutoLedger 基础 / 创新度 / 用户价值 / 技术难度 / 需要的数据 / 是否需真实样本 / 实现风险 / 是否值得做。

## 方向 1：可解释自动分类

**内容**：给出分类时**同时给出理由**。
例：「推测：餐饮 · 理由：时间 12:15 · 金额 23.50 · 过去相似交易 4 次，其中 3 次被你确认为餐饮」。

| 维度 | 评估 |
|---|---|
| SmartLedger 已有？ | **否** —— 只给 categoryId，无理由 |
| Seamless 已有？ | **否** |
| AutoLedger 基础 | **好** —— 已有五态 + 规则表（金额+时段→分类）+ 显式学习 |
| 创新程度 | **高**（三家都没有） |
| 用户价值 | **高** —— 直接兑现「推断不能伪装成事实」，用户能判断该不该信 |
| 技术难度 | **低** —— 规则命中时把命中的规则 id/特征存下来即可 |
| 需要哪些数据 | 规则表已有；需存 `suggestionReason`（规则 id + 命中特征） |
| 需真实样本？ | **否** |
| 实现风险 | 低 |
| **是否值得做** | **✅ 强烈建议，且成本最低、最能体现差异化** |

## 方向 2：本地个人消费模型

**内容**：输入 金额 / 时段 / 星期 / 频率 / 支付渠道 / 历史确认，逐渐形成**这个用户自己的**分类习惯。

| 维度 | 评估 |
|---|---|
| SmartLedger 已有？ | 🟡 只有「商户→分类」覆盖表 |
| Seamless 已有？ | **否**（注释写「后续可演进」= 未实现） |
| AutoLedger 基础 | **好** —— 已有「金额+时段」规则，是该模型的雏形 |
| 创新程度 | **高** |
| 用户价值 | 中高 —— 但**在无商户名的前提下，可用特征很少**，上限受制约 |
| 技术难度 | 中 —— 需要特征工程 + 简单统计（频率/时段分布） |
| 需要数据 | 至少数十笔**已确认**交易才有效 |
| 需真实样本？ | **是**（需真实多笔数据验证准确率） |
| 实现风险 | 中 —— **准确率不足时会污染分类**，必须保留「不给建议」的出口 |
| **是否值得做** | ✅ 值得，但**排在方向 1 之后**，且必须保留低置信度不给建议 |

## 方向 3：分类置信度分层

**内容**：高置信度 → 自动入账但标来源；中置信度 → 待确认；低置信度 → 仅保留日志。

| 维度 | 评估 |
|---|---|
| SmartLedger 已有？ | 🟡 解析期 HIGH/UNCERTAIN，**不落库** |
| Seamless 已有？ | **否** |
| AutoLedger 基础 | **好** —— 五态已是超集 |
| 创新程度 | 中（AutoLedger 已部分实现） |
| 用户价值 | 高 |
| 技术难度 | **低** |
| 需数据 | 置信度评分规则 |
| 需真实样本？ | **是**（阈值需真机数据标定） |
| 实现风险 | 低 |
| **是否值得做** | ✅ 值得，与方向 1 一起做 |

## 方向 4：官方账单自动对账 ★

**内容**：通知负责实时性，官方账单负责准确性。导入后自动匹配出漏记 / 重复 / 商户缺失 / 金额异常。
（完整评估见第 15.3 节。）

| 维度 | 评估 |
|---|---|
| SmartLedger 已有？ | **否**（只有自有 CSV 导入） |
| Seamless 已有？ | **否**（连导入都没有） |
| AutoLedger 基础 | 🟡 有 fingerprint 与原文表，缺导入 |
| 创新程度 | **高** —— **两家都没占坑** |
| 用户价值 | **极高** —— 一举解决商户名缺失、`[N条]` 漏账、重复账三个悬而未决的问题 |
| 技术难度 | 中（列名映射 + 匹配算法） |
| 需数据 | 微信/支付宝官方账单 CSV 样本（**用户可自己导出**） |
| 需真实样本？ | **是**（官方账单格式样本） |
| 实现风险 | 中 —— **匹配只标记为「疑似」，由用户确认，不自动改账** |
| **是否值得做** | **✅ 最值得做的核心差异化** |

## 方向 5：未知通知学习系统

**内容**：未知支付格式 → 保存样本 → 用户确认 → 加入测试样本 → Parser 升级。

| 维度 | 评估 |
|---|---|
| SmartLedger 已有？ | **否** |
| Seamless 已有？ | **否** |
| AutoLedger 基础 | **好** —— 已有 `debug_notification` 表 + `samples/` 目录 + 51 个测试 |
| 创新程度 | **高** |
| 用户价值 | 中（对用户间接，对产品演进直接） |
| 技术难度 | **低** —— 已有原文表，只需加「未知」标记 + 导出样本 |
| 需数据 | 真实未知通知 |
| 需真实样本？ | **是** |
| 实现风险 | 低 |
| **是否值得做** | ✅ 值得，成本极低，且**把「不猜格式」变成可积累的资产** |

## 方向 6：隐私中心

**内容**：展示「最近 7 天：读取通知 38 / 生成账单 26 / 忽略 12 / 上传服务器 0」+ 权限清单勾叉。

| 维度 | 评估 |
|---|---|
| SmartLedger 已有？ | 🟡 有 `PrivacyPolicyScreen`（**文案**，非实测数据） |
| Seamless 已有？ | **否** |
| AutoLedger 基础 | **好** —— 0.2.1 已有诊断计数 |
| 创新程度 | 中高 —— 差别在于「**实测计数**」而非「承诺文案」 |
| 用户价值 | **高** —— 把「数据不出本机」从口号变成可验证的证据 |
| 技术难度 | **低** |
| 需数据 | 已有的诊断计数 |
| 需真实样本？ | 否 |
| 实现风险 | 低 |
| **是否值得做** | ✅ 值得，与 AutoLedger 的隐私承诺天然契合 |

## 方向 7：社区 Parser / Rule 系统

**内容**：微信规则 / 支付宝规则 / 工行规则 / 建行规则 / 招行规则可独立更新。

| 维度 | 评估 |
|---|---|
| SmartLedger 已有？ | **否**（全硬编码） |
| Seamless 已有？ | **否**（全硬编码） |
| AutoLedger 基础 | 🟡 已有 `category_rules` 表，但 Parser 正则仍硬编码 |
| 创新程度 | **高** |
| 用户价值 | 中（多渠道后才明显） |
| 技术难度 | **高** —— 需要规则 DSL + 版本管理 + 分发渠道 |
| 需数据 | 大量渠道样本 |
| 需真实样本？ | **是（大量）** |
| 实现风险 | **高** —— 规则错误会静默产生错误账单；且**分发规则文件涉及安全**（不可执行代码） |
| **是否值得做** | ⚠ **暂缓**。等 Parser 模块化 + 多渠道落地后再议。当前做属于过早抽象 |

## 方向 8：疑似重复而非静默删除 ★

**内容**：金额一致 + 时间接近 + 来源不同 → **不删除、不合并**，显示「可能重复」，由用户确认。

| 维度 | 评估 |
|---|---|
| SmartLedger 已有？ | ❌ 反面 —— **静默合并** |
| Seamless 已有？ | ❌ 反面 —— **静默跳过** |
| AutoLedger 基础 | **好** —— 已有 fingerprint 唯一索引（零误杀） |
| 创新程度 | **高** —— **两家都选了静默，这是明确的价值观差异** |
| 用户价值 | **高** —— 直接兑现「不要静默误删真实账单」 |
| 技术难度 | 低–中 |
| 需数据 | 无特殊 |
| 需真实样本？ | 否（算法），**是**（阈值标定） |
| 实现风险 | 低 —— 因为**只标记不处理** |
| **是否值得做** | **✅ 强烈建议**，与第 9.4 节三层去重架构配套 |

## 24.9 创新优先级建议

```
立即做（成本低、差异化强、不依赖样本）：方向 1 可解释分类 + 方向 8 疑似重复 + 方向 6 隐私中心
短期做（依赖少量样本）：方向 3 置信度分层 + 方向 5 未知通知学习
中期做（依赖官方账单样本）：方向 4 官方账单自动对账 ★ 核心差异化
长期/暂缓：方向 2 个人消费模型、方向 7 社区规则系统
```

---

# 25. 推荐开发路线

## 25.1 铁律：真机验收完成前不要大规模重构

AutoLedger 当前**正在真实朋友手机（OPPO Reno 10）上验收，且 0.2.0 未记账根因未定位**。
在这个状态下做架构重构，会**同时引入新变量**，让「为什么没记账」更难排查。

**真机验收前不要动**
- ❌ Parser 模块化重构（`NotificationNormalizer` + `ParserRegistry` + sealed `ParseResult`）
- ❌ 数据模型改动（加 `transactionType`、加 `Category` 独立表、改字段）
- ❌ Room 迁移（保持 v4）
- ❌ 引入 Hilt / 新依赖
- ❌ 去重算法替换
- ❌ 保活五层全套
- ❌ UI 大改
- ❌ 任何「顺手优化」

**真机验收前可以动（且应该动）—— 全部是「取证 + 诚实展示」，不改记账语义**
- ✅ 采集字段补全：`flags` / `FLAG_GROUP_SUMMARY` / `groupKey` / `notification.group` / `id`
  （**回答 `[N条]` 语义的前提，纯取证**）
- ✅ 剥离 `[N条]` 时**存下 N 值** `aggregatedCount`
- ✅ **覆盖安装后提示重授权**（`MY_PACKAGE_REPLACED`）—— 可能直接就是未记账原因之一
- ✅ 监听状态改三态 + 进程内 binder 状态位 + 假断开自愈（**用于排查，不改记账**）
- ✅ 诊断日志补「本次收到 N 条、记账 M 条、忽略 K 条」的分类计数
- ✅ release 日志 `BuildConfig.DEBUG` 门控

> 这一组的共同特征：**只增加可见性，不改变任何一笔账的结果**。真机排查需要它们。

## 25.2 验收后的版本路线

### AutoLedger 0.3 —— 稳住监听（**P0**）
**主题：聚合通知取证 + 待确认 + 监听稳定性。目标是「该记的都记到，且知道为什么」。**
- 采集字段补全（flags / groupKey / group / id）+ `aggregatedCount`
- `MY_PACKAGE_REPLACED` 提示重授权
- 监听三态 + binder 状态位 + `markAliveFromNotification` 自愈 + `requestRebind`
- 一套低频巡检（WorkManager 15–30 分钟，**只做这一套**）
- `ParseResult` 引入（**最小改动版**）：`Success` / `NeedsReview` / `Ignore` / `Unknown`
- 待确认**落 Room**（新表 `pending_transactions`），App 内列表处理，**不发系统通知、不用悬浮窗**
- 确认页展示通知原文 + 可改金额/类型/商户
- `[N条]` 归一化（全角转半角、`￥`/`＄`→`¥`）+ 存 N 值
- **去重第一层增强**：`key` 作主去重键（应对微信更新同一通知）

### AutoLedger 0.4 —— Parser 模块化 + 第二渠道（**P1**）
**主题：把巨石拆开，让加渠道变便宜。**
- `NotificationNormalizer`（归一化 + 聚合标记）
- `GroupResolver`（独立类，**遍历全部子通知**，不做同包任意回退）
- `ParserRegistry` + `PaymentParser` 接口 + `WeChatParser` / `AlipayParser`
- 第一批银行（建议先 1–2 家，如工行括号式、招行）
- `Unknown` 样本收集 → `samples/` 目录化（对应创新方向 5）
- 营销噪声双闸门（强信号 + 噪声词表，**顺序：先放行真实账务再判噪声**）

### AutoLedger 0.5 —— 交易类型 + 跨渠道去重（**P1–P2**）
**主题：收入 / 退款 / 转账 + 不误杀的多层去重。**
- `TransactionKind { EXPENSE, INCOME, REFUND, TRANSFER_OUT, TRANSFER_IN }`
- 退款 `originalTransactionId` 关联；转账 `transferPairId` 成对
- 统计口径显式分离（退款冲减 / 转账单列）
- **三层去重**（第 9.4 节）：严格指纹 → 高置信度关联（`relatedTransactionId`）→ 疑似重复提示
- **绝不静默删除/合并**

### AutoLedger 0.6 —— 可解释分类 + 置信度（**P1**）
**主题：把「推测」变成可判断的。**
- 分类**理由**（命中的规则 id + 金额/时段/频率特征）—— 创新方向 1
- 置信度分层（高自动入账但标来源 / 中待确认 / 低只留日志）—— 创新方向 3
- 个人消费模型（星期/频率/渠道特征）—— 创新方向 2，**保留「不给建议」出口**
- 隐私中心（实测计数 + 权限勾叉）—— 创新方向 6

### AutoLedger 0.7 —— 官方账单导入 + 自动对账（**P2，核心差异化**）
**主题：用官方账单补上通知给不了的信息。**
- 微信 / 支付宝官方账单 CSV 导入（**按列名映射**，缺失列明确报错不猜）
- BOM 处理 + 引号状态机（第 19 章 20 项）
- **逐行导入报告**（成功 / 跳过 / 失败 + 原因）—— 禁止静默
- 自动对账：漏记 / 重复 / 金额异常 / **补商户名**
- 匹配**优先用交易单号**，无单号才退化到 金额+时间+商户；**只标记疑似，由用户确认**
- 导出 + 备份到公共目录 + 每周自动备份 —— 创新方向 4

### 0.8+ 暂缓
- 社区 Parser/Rule 系统（创新方向 7）—— 等多渠道落地后再议
- 预算（若做，参考 SmartLedger 结构但金额必须 BigDecimal）

## 25.3 路线的一条主线

**从「把该记的记对」→「让用户知道哪些是猜的」→「用官方账单把猜的变成真的」。**
这条主线完全建立在 AutoLedger 的核心原则上（推断不装事实、不静默误删、数据不出本机），
同时利用了两个参考项目都没占的空位。**不是把它们的功能抄齐。**

---

# 26. 仍需要真实样本才能确认的问题

> 参考项目源码**无法回答**下列任何一条。全部需要 AutoLedger 自己的真机样本。

## 26.1 `[N条]` 与通知结构（最高优先级）

| # | 问题 | 如何取证 | 影响 |
|---|---|---|---|
| 1 | `[N条]` 的 N 是**未读数**还是**交易聚合数** | **连续做两笔支付**，看 N 是否跳变 | 决定「连做多笔会不会丢账」 |
| 2 | 清空微信支付会话未读后付款，前缀是否消失 | 让测试者读完未读再付一笔 | 排掉未读摘要假设 |
| 3 | 那条真实通知的 `flags` 是否含 `FLAG_GROUP_SUMMARY`(0x200) | **补采集字段后重采**（采集盲区） | 决定是否走组补全 |
| 4 | `groupKey` / `notification.group` / `key` 的实际取值 | 同上 | 决定组匹配能否成立 |
| 5 | `notificationId` 在多笔支付间是否恒定 | 同 1 的测试一并观察 | 决定去重能否用 id |
| 6 | 微信是否会**更新**同一通知（同 key 二次回调） | 同 1 | 决定 `key` 作主去重键是否可行 |

## 26.2 解析边界

| # | 问题 | 如何取证 |
|---|---|---|
| 7 | 其他支付场景的通知格式：付款码 / 小程序 / 转账 / 收款 / 退款 / 零钱提现 | 各做一笔小额 |
| 8 | 带前导零的小额真实写法（`¥0.01` / `¥0.10`） | 支付 0.01 元 |
| 9 | 是否存在**任何**场景会带商户名 | 多场景尝试；**目前唯一样本（扫商户码）不含** |
| 10 | 同金额连续支付（如连买两杯 ¥15）通知长什么样 | 连续两笔 |
| 11 | 营销/企业号噪声文案的真实形态 | 收集几条微信支付会话外的推送 |

## 26.3 通知里没有 ≠ 微信里没有（PROJECT_CONTEXT 遗留）

**验证方法（用户自己能做，不用麻烦朋友）**：打开微信（PC 或手机）→ 进「微信支付」会话 →
翻一笔**自己付出去**的记录 → 看消息完整内容有没有「收款方：XXX」/「向 XXX 付款」。
**注意要看付款那种，收款消息格式可能不同。**

三种结果对应三条路：
1. 消息里有 → 通知把它截掉了，通知这条路拿不到，但信息在可合法访问的位置
2. 消息里也没有 → 商户名只存在于**账单**里，金额+时段方案就是约束内的上限，
   **官方账单导入是唯一补救**（第 15 章）
3. 顺带可排掉 `[N条]` 未读假设

## 26.4 监听稳定性（直接关系当前未记账问题）

| # | 问题 | 如何取证 |
|---|---|---|
| 12 | OPPO Reno 10 上监听是否真的收到回调 | 0.2.1 诊断版：收一条普通微信测试消息（**不需要付款**） |
| 13 | 覆盖安装后通知使用权是否被撤销 | 装完看系统设置 + 加 `MY_PACKAGE_REPLACED` 日志 |
| 14 | 长时间运行监听是否被回收 | 过夜后看三态显示与 binder 状态 |
| 15 | 不同 ROM（MIUI/EMUI/ColorOS/OriginOS）对通知使用权与后台的限制差异 | 需多设备；**两项目都没有实测数据** |

## 26.5 官方账单格式

| # | 问题 | 如何取证 |
|---|---|---|
| 16 | 微信账单 CSV 的确切列名、编码、表头说明行 | 用户自己导出一份 |
| 17 | 支付宝账单 CSV/Excel 的列结构 | 同上 |
| 18 | 是否都有**交易单号**（决定对账匹配精度） | 同上 |

## 26.6 参考项目自身的「未确认」（本报告已标注）

- SmartLedger「是否曾修复微信付款码/聚合漏账」—— **无 `.git` 历史，未确认**。
- SmartLedger README 版本 v1.0.24 vs 实际 1.0.28 —— 文档过期。
- Seamless README 称「6 家国产 ROM 引导路径」—— **是设置页文案，未逐行核对**（❓）。
- 两项目的保活组合在真实国产 ROM 上的实际效果 —— **均无实测数据**，只有代码与宣称。

---

# 27. 最终建议

## 27.1 五条最重要的判断

**1. `[N条]` 只能靠自己取证，参考项目帮不上忙。**
SmartLedger 刻意回避了 N 的语义，Seamless 完全不处理。
**先把采集字段补全（flags / groupKey / group / id / N 值），再谈算法。**

**2. 不要抄参考项目的去重。**
两家都是「X 秒内同额 = 同一笔」的静默合并/删除，**必杀真实账单**（同额连续消费）。
AutoLedger 现有的 fingerprint 唯一索引**在「不误杀」这一点上是对的**。
要补的是**跨渠道关联**，且必须走「只标记疑似、由用户确认」。

**3. 不要抄参考项目的分类器。**
两家都建立在「商户名拿得到」的前提上，**这个前提已被 AutoLedger 真机证伪**。
要抄的是**优先级结构**和**顺序敏感规则**，判据仍然是 AutoLedger 自己的「金额 + 时段」。

**4. AutoLedger 当前在数据正确性上领先，不要被带偏。**
BigDecimal 字符串落库、五态区分、显式勾选学习、fingerprint 唯一索引、Room v1→v4 迁移链 ——
**两项目在这五件事上全都是反面教材**（Double / 分类当事实 / 隐式学习 / 无唯一索引 / version=1 无迁移）。

**5. 真正的差异化是「官方账单导入 + 自动对账」，两家都没占坑。**
它一举解决商户名缺失、`[N条]` 漏账、重复账三个问题，且**隐私干净**（用户主动导入、纯本机解析）。
配「可解释分类 + 疑似重复提示 + 隐私中心」，就是 AutoLedger 自己的产品主张，
而不是 SmartLedger 或 Seamless 的复制品。

## 27.2 三条不该做的事

1. **不要在真机验收完成前重构**（第 25.1 节的铁律）。当前只做「取证 + 诚实展示」那一组。
2. **不要因为参考项目权限多就照搬权限面**。该抄的是**算法**，不是**权限**。
   AutoLedger 的「只用官方 NotificationListenerService」原则是对的。
3. **不要为「适配国产 ROM」写厂商分支代码**。SmartLedger 零厂商分支，靠通用策略；
   Seamless 的「6 家适配」只是设置页文案。真正有用的是**状态诚实 + 有限次自愈 + 明确提示用户去设置**。

## 27.3 交给下一个开发 Agent 的最小启动清单

```
真机验收前（取证 + 诚实展示，不改记账语义）：
  1. NotificationData / NotificationExtractor 增加 flags、isGroupSummary、groupKey、group、id
  2. 剥离 [N条] 时存 aggregatedCount
  3. 加 PackageReplacedReceiver（MY_PACKAGE_REPLACED）→ 提示重新授予通知使用权
  4. 监听三态 + 进程内 AtomicBoolean + markAliveFromNotification
  5. release 日志 BuildConfig.DEBUG 门控
  6. 诊断计数分类（收到/记账/忽略/重复/未知）
每完成一条：更新 PROJECT_CONTEXT.md（第 5、6 节尤其要核对）。
```

## 27.4 本轮的边界声明

- 本轮**未修改 AutoLedger 任何源代码**，只写了 `docs/research/` 下 3 个文件。
- 本报告所有结论**均标注了项目 + 文件 + 类/函数**；无源码依据的一律写「未确认」，**没有脑补**。
- README 只作「宣称」参考，凡与源码不符处已在第 5.4、26.6 节标注。
- 参考目录是源码包、**无 `.git`**，因此无法考证「是否曾修复某次漏账」——已如实标注为未确认。
- 研究过程日志见 `CLAUDE_RESEARCH_LOG.md`（条目 001–006，含一条对自身的更正），
  接力状态见 `CLAUDE_HANDOFF.md`。

（完）
