# CLAUDE_RESEARCH_LOG.md — AutoLedger 竞品源码研究

> 本文件是 **Claude Code** 的研究日志。与 Codex 的日志（CODEX_RESEARCH_LOG.md）互不覆盖。
> 规则：完成一块，记录一块。接力状态见 `CLAUDE_HANDOFF.md`。
> 本轮**不改 AutoLedger 源码**，只读 `D:\ledger reference\` 下两个参考项目。
>
> **2026-09-28 政策更新**：本日志写作时执行「按用户默认原则统一按【A】独立实现」的旧原则，相关表述为当时的历史决策记录，保持原样。该默认原则已废止，现行开源复用政策见 `PROJECT_CONTEXT.md` 第 1 节（MIT 范围内允许参考/复用/移植/改写，须履行 License/Copyright 义务）。

---

### 时间
2026-09-23 18:55

### 当前研究主题
第 0 步：身份确认 + 研究目录初始化 + LICENSE / 版权检查

### 已读取文件
AutoLedger：
- D:\autoledger\AGENTS.md（全文）
- D:\autoledger\PROJECT_CONTEXT.md（目录已读，正文分段进行中）

SmartLedger：
- SmartLedger-master\LICENSE
- SmartLedger-master\README.md（前 40 行）
- app\src\main\java\com\smartledger\**（目录树全量枚举）

Seamless：
- seamless-bookkeeping-main\LICENSE
- seamless-bookkeeping-main\README.md（前 40 行）
- app\src\**（目录树全量枚举）

### 已确认事实
- 身份：**Claude Code**。日志 = `CLAUDE_RESEARCH_LOG.md`，接力 = `CLAUDE_HANDOFF.md`。
- 参考项目真实目录名（实测，非猜测）：
  - `D:\ledger reference\SmartLedger-master`
  - `D:\ledger reference\seamless-bookkeeping-main`
  - 注意 Seamless 目录名是 `seamless-bookkeeping-main`（GitHub archive 命名），不是 `Seamless Bookkeeping`。
- `D:\autoledger\docs\research\` 此前**不存在**，本轮首次创建。**不存在其他 Agent 的日志**，无历史记录需要消化。
- **SmartLedger LICENSE = MIT**，`Copyright (c) 2026 SmartLedger`。
- **Seamless LICENSE = MIT**，`Copyright (c) 2026 Dyki`。
- 两项目**均无 NOTICE / COPYING** 文件（`find . -iname "NOTICE*" -o -iname "COPYING*"` 空结果）。
- **源码文件头均无版权声明**（抽查 SmartLedger 5 个、Seamless 5 个 .kt，直接从 `package` 声明开始）。
- SmartLedger 源码规模：60 个 `.kt`。Seamless：47 个 `.kt`。
- SmartLedger README 自述版本 **v1.0.24**，GitHub 仓库 `huanghhcri/SmartLedger`。
- Seamless README 自述 **MVP 阶段**，解析规则覆盖率约 80%，明确承认「微信扫码收款 + vivo 系统无障碍/通知拦截」暂未支持。

### 证据
| 项 | 项目 | 路径 | 依据 |
|---|---|---|---|
| MIT | SmartLedger | `SmartLedger-master/LICENSE` | 文件全文，标准 MIT 模板 |
| MIT | Seamless | `seamless-bookkeeping-main/LICENSE` | 文件全文，标准 MIT 模板 |
| 无 NOTICE | 两者 | 根目录 | `find` 无命中 |
| 无文件头版权 | 两者 | `app/src/**/*.kt` | 抽样 `head -5` |

### 当前判断
- MIT 允许：使用 / 修改 / 再分发 / 商用 / 私用 / 再许可。义务：**在所有副本或实质部分中保留 copyright notice 与 permission notice**。**无专利条款**（MIT 不含 express patent grant，与 Apache-2.0 不同）。
- 因此两个项目在法律上都属于【B】（许可证允许直接复用，须保留来源 + License + Copyright）。
- 但按用户默认原则，**优先按【A】处理：理解算法思想后，按 AutoLedger 架构独立实现**。禁止改名 / 改结构 / AI 重写来规避许可证——那种做法既不道德也不改变「衍生作品」性质。
- 一处需要特别注意的合规风险：SmartLedger 的 `util/UpdateChecker.kt` 表明它有**联网检查更新**能力，这与 AutoLedger「不联网、不上传」原则冲突（细节待读源码）。
- Seamless 的 `notification/accessibility/*` 共 7 个文件是**无障碍采集**实现，**直接违反 AutoLedger 硬约束**（不使用无障碍模拟点击 / 读取界面）。这块只能做「可行性边界」研究，**不得借鉴其实现**，知识产权分类应为【C】。

### 尚未确认
- SmartLedger `UpdateChecker` 具体请求什么域名、是否上传任何本地数据（未读源码）。
- Seamless 无障碍模块的 `AccessibilityCaptureService` 是否真的读取微信聊天界面内容（未读源码）。
- 两项目 Gradle 依赖里是否有第三方非 MIT / 传染性许可证（如 GPL），这会影响整体分发合规（未读 `app/build.gradle.kts`）。
- 两项目是否有 `proguard` / `rules.keep`（Seamless 有 `app/src/main/keepRules/rules.keep`，用途未确认）。

### 下一步准确动作
1. 读取 `D:\ledger reference\SmartLedger-master\app\build.gradle.kts` 与 `seamless-bookkeeping-main\app\build.gradle.kts`，列出全部依赖及许可证线索（是否有 GPL/商业 SDK）。
2. 读取 `SmartLedger-master\app\src\main\java\com\smartledger\util\UpdateChecker.kt`，确认是否联网、请求地址、是否上传数据。
3. 读取 `SmartLedger-master\app\src\main\java\com\smartledger\ui\settings\PrivacyPolicyScreen.kt`，确认其隐私声明与源码实际行为是否一致。
4. 读取 `seamless-bookkeeping-main\app\src\main\java\com\bookkeeping\app\notification\accessibility\AccessibilityCaptureService.kt`，确认无障碍读取范围。
5. 将上述结果作为日志第 002 条落盘，并同步更新 `CLAUDE_HANDOFF.md`。

---

### 时间
2026-09-23 19:05

### 当前研究主题
第 002 条：AutoLedger 基线确认 + 依赖许可证合规 + AndroidManifest 权限对比 + 隐私行为核查

### 已读取文件
AutoLedger：
- PROJECT_CONTEXT.md 第 4、5、6、7、8、9、23 节

SmartLedger：
- app\build.gradle.kts
- app\src\main\AndroidManifest.xml
- app\src\main\java\com\smartledger\util\UpdateChecker.kt

Seamless：
- app\build.gradle.kts
- app\src\main\AndroidManifest.xml
- app\src\main\java\com\bookkeeping\app\notification\accessibility\AccessibilityCaptureService.kt

### 已确认事实

**A. AutoLedger 真实基线（不得用「理想中的 AutoLedger」比较）**
- 版本 0.2.1 / versionCode 3 / Room v4 / 51 个 JVM 测试。
- **OPPO Reno 10 真机 0.2.0 未记账，根因未定位**。0.2.1 是诊断版，只留下 `samples/2026-09-23-real-device-listener-only.txt` 中 17:04:18 一条**连接事件**，没有微信通知事件。
- 已确认的诊断缺陷：旧版记账路径排在原文日志之前，保存/分类失败会连带跳过原文日志（0.2.1 已用 `NotificationProcessor` 拆开保护）。
- **真实样本**（`samples/2026-09-22-wechat-pay-9.00.txt`）：`title=微信支付`，`text=[11条]微信支付: 已支付¥9.00`，金额在 **text** 不在 bigText；`template` **为空**（不是 BigTextStyle）；bigText/textLines/subText 全空；**extras 无任何微信自定义键**；`notificationId=-656511598`，`notificationKey=0|com.tencent.mm|-656511598|null|10310`。
- **微信支付通知没有商户名**，且扫商户码付款同样没有（真机实测）。→ 按商户自动归类的原始设计不成立。
- AutoLedger 已明确支持的状态语义：未分类 / 推测 / 规则推测 / 已确认 / 旧版待复核。**只有用户显式勾选「学习」才生成规则**。
- AutoLedger 未验证清单中与本轮直接相关的：**`[N条]` 的 N 是未读数还是交易聚合数**、`notificationId` 是否恒定、通知更新/重复投递行为、同金额连续支付。

**B. LICENSE（已确认）**
- SmartLedger：MIT，`Copyright (c) 2026 SmartLedger`。
- Seamless：MIT，`Copyright (c) 2026 Dyki`。
- 两者无 NOTICE/COPYING，源码文件头无版权行 → **MIT 义务只需保留根目录 LICENSE 文件 + 上述 Copyright 行**。
- **MIT 无 express patent grant**（与 Apache-2.0 不同）。

**C. 依赖许可证**
- SmartLedger 全部依赖：AndroidX（Compose BOM / core-ktx / lifecycle / activity-compose / navigation / material3 / material-icons-extended）+ Room（runtime/ktx/compiler）+ **androidx.work:work-runtime-ktx:2.10.0**。无第三方非 AndroidX 库。
- Seamless 依赖：同上 AndroidX + Room + **Hilt**（Apache-2.0）+ **kotlinx-coroutines-android**（Apache-2.0）+ **Vico**（`libs.vico.compose.m3`，图表库，MIT）+ DataStore。
- **结论：两项目依赖树不含 GPL/AGPL/商业 SDK，整体分发合规风险低。**

**D. 权限对比（AndroidManifest 实读）**
| 权限 | SmartLedger | Seamless | AutoLedger 原则 |
|---|---|---|---|
| INTERNET | ✅ 有 | ❌ 无 | ❌ 不要 |
| BIND_NOTIFICATION_LISTENER_SERVICE | ✅ | ✅ | ✅ 唯一采集通道 |
| SYSTEM_ALERT_WINDOW（悬浮窗） | ✅ | ❌ | ❌ 不要 |
| FOREGROUND_SERVICE + SPECIAL_USE | ✅ | FOREGROUND_SERVICE + **DATA_SYNC** | 待定 |
| POST_NOTIFICATIONS | ✅ | ✅ | 待定 |
| RECEIVE_BOOT_COMPLETED | ✅ | ❌ | 待定 |
| RECEIVE_SMS / READ_SMS | ✅ | ✅ | ❌ 不要（当前） |
| REQUEST_IGNORE_BATTERY_OPTIMIZATIONS | ✅ | ❌ | 待定 |
| REQUEST_INSTALL_PACKAGES | ✅ | ❌ | ❌ 不要 |
| BIND_ACCESSIBILITY_SERVICE | ❌ | ✅ | ❌ **硬约束禁止** |

**E. 隐私行为**
- **SmartLedger `UpdateChecker` 只读不写**：`GET https://api.github.com/repos/huanghhcri/SmartLedger/releases/latest`，只发 `Accept` 与 `User-Agent: SmartLedger-Android` 两个头，**不上传任何本地数据**。另用 `HttpURLConnection` 下载 APK 到 `cacheDir/apk`，支持 HTTP Range 断点续传，再 `REQUEST_INSTALL_PACKAGES` 调起安装。
- **判断**：SmartLedger 的联网是「更新检查 + 自更新」，**不构成数据外泄**，但**仍需 INTERNET 权限**，与 AutoLedger「不申请无关权限 / 数据不出本机」的对外承诺不一致。分类为【C】（不建议借鉴）。
- **Seamless `AccessibilityCaptureService`**：`onAccessibilityEvent()` → `rootInActiveWindow` → `root.refresh()` → `dumpTree()` 打印**完整 UI 树**（DEBUG 下）→ `AccessibilityExtractor.extract(root, event)` 读 UI 文本抽金额。限制在 `com.tencent.mm` + `com.eg.android.AlipayGphone` 两包（由 `xml/accessibility_service_config` 限定），默认关闭需用户在系统无障碍里手动勾选。自带 `shouldEmit()` 用 `source|amountCents|type` 做 30 秒内短路。
- **判断**：这正是读取微信界面内容，**直接违反 AutoLedger 硬约束**。分类为【C】，只研究「通知抓不到的场景有哪些」这个边界问题，实现一行都不得借鉴。
- Seamless 的 `keepRules/rules.keep` 用途未确认（可能是 Hilt/反射 keep 规则）。

### 证据
| 结论 | 项目 | 文件 | 位置 |
|---|---|---|---|
| 只查更新不上传 | SmartLedger | `util/UpdateChecker.kt` | `checkUpdate()`，`URL(API_URL)` + `conn.setRequestProperty` 仅 2 个头 |
| 依赖无 GPL | 两者 | `app/build.gradle.kts` | dependencies 块全文 |
| 有无障碍采集 | Seamless | `notification/accessibility/AccessibilityCaptureService.kt` | `onAccessibilityEvent()` 调 `rootInActiveWindow` |
| 有 SMS 通道 | 两者 | `AndroidManifest.xml` | `READ_SMS`/`RECEIVE_SMS` |
| 有悬浮窗 | SmartLedger | `AndroidManifest.xml` | `SYSTEM_ALERT_WINDOW` + `FloatingWindowService` |

### 当前判断
- 知识产权总判定：**两项目均为 MIT，法律上都可【B】级复用**（保留 LICENSE + Copyright 行）。但按用户默认原则，**统一按【A】独立实现**。
- 例外必须【C】的：Seamless 全部 `notification/accessibility/*`（7 个文件）、SmartLedger 的 `UpdateChecker` / `REQUEST_INSTALL_PACKAGES` 自更新链路。
- **对 AutoLedger 的直接启发（不是借鉴代码，是结论）**：SmartLedger 同时要了 SMS + 通知 + 悬浮窗 + 安装包，权限面比 AutoLedger 大一个量级。AutoLedger 现在的「只用 NotificationListenerService」原则**是对的，不要因为对方功能多就照抄权限**。真正该抄的是**算法**（聚合通知、去重、待确认），不是**权限面**。
- **一个必须在最终报告里讲清的事实**：SmartLedger 的「模糊确认」用了 `ConfirmPaymentActivity` + `FloatingWindowService`（悬浮窗）。AutoLedger 若要做「待确认」，**不需要悬浮窗**，用 App 内待确认列表即可，避免多要 `SYSTEM_ALERT_WINDOW`。

### 尚未确认
- SmartLedger 的 `NotificationParser` / `PaymentNotificationListener` 如何处理 `[N条]`（**P0 首要问题**）。
- SmartLedger `DedupHelper` 的匹配字段与时间窗口。
- SmartLedger `PendingConfirmStore` 的数据形态（内存 / DataStore / Room）。
- Seamless `TransactionRepository.insertIfNotDuplicate()` 的 60 秒窗口实现（README 自述「60 秒内同来源同金额」）。
- SmartLedger 金额类型是否 `Double`（AutoLedger 硬约束要求 BigDecimal）。
- SmartLedger `ListenerWatchdog` / `ListenerRebindScheduler` / `ListenerWakeReceiver` 的保活机制（Manifest 里注册了 `ListenerWakeReceiver`，但源码树里**没有** `util/ListenerWakeReceiver.kt` —— 见下方「重要发现」）。
- Seamless `keepRules/rules.keep` 内容。

### 下一步准确动作
1. **P0 专项**：读取 `SmartLedger-master\app\src\main\java\com\smartledger\service\PaymentNotificationListener.kt` 全文，用 `grep -n` 搜 `getActiveNotifications|groupKey|isGroupSummary|group|条|summary|child`，确认 [N条] 处理入口与是否遍历同组子通知。
2. 读取 `SmartLedger-master\app\src\main\java\com\smartledger\service\NotificationParser.kt` 全文，记录入口函数签名、输入类型、返回类型、金额解析正则、是否剥离 `[N条]` 前缀。
3. 读取 `SmartLedger-master\app\src\main\java\com\smartledger\service\DedupHelper.kt` 全文。
4. 读取 `SmartLedger-master\app\src\main\java\com\smartledger\service\PendingConfirmStore.kt` 与 `ConfirmPaymentActivity.kt`。
5. 读取 `seamless-bookkeeping-main\app\src\main\java\com\bookkeeping\app\notification\PaymentNotificationListenerService.kt`、`NotificationParser.kt`、`data\repository\TransactionRepository.kt`。
6. 每块完成立即落盘。

---

### 时间
2026-09-23 19:25

### 当前研究主题
**P0 核心：微信 `[N条]` 聚合通知 —— SmartLedger 完整实现还原（1/3）**

### 已读取文件
SmartLedger：
- service\PaymentNotificationListener.kt（全文）
- service\NotificationParser.kt（第 1-200、200-380、380-520 行，即全文分三段）
- service\DedupHelper.kt（全文）
- service\PendingConfirmStore.kt（全文）

Seamless：
- notification\PaymentNotificationListenerService.kt（全文）
- notification\NotificationListenerHelper.kt（全文）
- notification\NotificationParser.kt（全文）
- data\repository\TransactionRepository.kt（全文）
- data\local\entity\TransactionEntity.kt（全文）

### 已确认事实：SmartLedger 对 `[N条]` 的 17 问对照

| # | 调查项 | 结论 | 证据 |
|---|---|---|---|
| 1 | 专门识别 [N条]？ | 是 | NotificationParser.looksLikeGroupedSummary() L426-431 |
| 2 | N 被理解为什么？ | 不理解为任何计数语义。N 只是「可能被聚合折叠」的启发式标记 | 注释原文「是否像「[N条]」聚合摘要（金额可能在同组子通知里）」 |
| 3 | 认为是未读数？ | 否。全源码无「未读」概念 | grep 未读 无命中 |
| 4 | 属于 Notification Group？ | 部分。主判据是系统 flag，文本正则只是兜底 | PaymentNotificationListener L143-150 |
| 5 | 调 getActiveNotifications()？ | 是（Kotlin 属性 activeNotifications，即该 API） | enrichPaymentTextFromGroup() L487-545 |
| 6 | 检查 groupKey？ | 是 | L498 取 sbn.groupKey；L533 child.groupKey == groupKey |
| 7 | notificationKey？ | 是，但只用于排除自身 | L531 it.key != sbn.key |
| 8 | postTime？ | 是。子通知按 postTime 倒序；补全后用子通知 postTime 作记账时间；回退窗口用 postTime 差 5 分钟 | L503 / L520 / L538-540 |
| 9 | 遍历同组通知？ | 是（同组匹配优先） | L529-534 |
| 10 | 遍历子通知？ | 是，但显式排除 FLAG_GROUP_SUMMARY | L502 |
| 11 | 缓存历史通知？ | 否。只读当前 activeNotifications 快照，无历史缓存 | 全类无 cache 字段 |
| 12 | 延迟等待通知完整？ | 否。onNotificationPosted 内同步完成，无 Handler 延迟、无二次回调 | L150-165 |
| 13 | 二次查询 activeNotifications？ | 否，每次事件只查一次 | enrichPaymentTextFromGroup 开头一次 |
| 14 | 区分 summary / child？ | 是 | L143 取 FLAG_GROUP_SUMMARY；L502 排除 summary |
| 15 | 防 summary+child 重复记账？ | 部分，靠 DedupHelper 时间窗静默合并，不是结构性防止 | saveAutoTransaction -> DedupHelper.findDuplicate |
| 16 | 曾修复付款码/聚合漏账？ | README 宣称已支持，源码有对应实现（付款码正则 + enrichPaymentTextFromGroup），但「是否为修复某次漏账」无 git 历史可考（参考目录是源码包，无 .git）。**未确认** | README 聚合通知补全条目 |
| 17 | 专门 Group Resolver？ | 否。无独立类，逻辑全部内联在 enrichPaymentTextFromGroup() | 目录树无 *GroupResolver* |

### 已确认事实：SmartLedger `[N条]` 完整处理链（真实还原）

```
onNotificationPosted(sbn)
  |- extractNotificationText(extras)      6 路取文本：EXTRA_TEXT / EXTRA_BIG_TEXT /
  |                                       EXTRA_TEXT_LINES / EXTRA_SUB_TEXT+SUMMARY_TEXT /
  |                                       EXTRA_INFO_TEXT / EXTRA_MESSAGES(MessagingStyle)
  |                                       含 addIfNew() 互含去重（保留更长者）
  |- tickerText 追加进 content
  |- normalizeNotificationText(title + content)
  |     |- 剥离 [2条] [10条]（全角）【10条】(10条) 及「11条微信支付」式裸前缀
  |     |- 全角数字转半角，￥ 与 ＄ 统一为 ¥，压缩空白
  |- isGroupSummary = (flags and FLAG_GROUP_SUMMARY != 0)
  |- looksGrouped = isGroupSummary || looksLikeGroupedSummary(text)
  |- needGroupEnrich = 监控包名 && looksGrouped
  |                    && !hasPayableAmountSignal(text)   // 正文已有金额就不补全
  |                    && !hasBankLedgerSignal(text)
  |- [若 needGroupEnrich] enrichPaymentTextFromGroup(sbn)
  |     |- activeNotifications
  |     |- children = 同包 && key != 自身 && 非 GROUP_SUMMARY，按 postTime 倒序
  |     |- 第一轮 sameGroup: groupKey 相等 || notification.group 相等
  |     |     `- pickFrom() 取第一条 looksLikeLedgerChild() 的子通知
  |     |- 第二轮 recent: abs(sbn.postTime - child.postTime) <= 300_000ms（同包 5 分钟）
  |     |     `- pickFrom() 同上
  |     `- 命中则用 child 的 title / content / postTime 覆盖
  |- [若 isGroupSummary] 闸门：必须监控包名 && (looksLikeLedgerChild 或 含已支付/付款/动账)，否则 skip
  |- 过滤：信贷(白条/花呗/借呗/金条) -> 营销噪声 -> 银行无动账信号 -> 聊天/电商无强支付信号
  |- NotificationParser.parse(title, content, packageName) -> ParsedPayment
  |- shouldAskConfirm(parsed)  -> UNCERTAIN 走 PendingConfirmStore + ConfirmPaymentActivity
  `- saveAutoTransaction() -> DedupHelper -> Room insert
```

**关键结论 1（对 AutoLedger 最重要）：SmartLedger 的「补全」只取一条子通知。**
`pickFrom()` 的 `for (child in list) { ... return EnrichedPayText(...) }` **第一个命中即 return**。
因此若 `[N条]` 真的聚合了 N 笔交易，SmartLedger **最多只记 1 笔**，其余 N-1 笔**静默漏记**。
SmartLedger **没有**把 `[N条]` 拆成 N 笔的任何机制（全源码无循环生成多笔交易的代码）。

**关键结论 2：对 AutoLedger 的真实样本，SmartLedger 的补全根本不会触发。**
样本 `text = [11条]微信支付: 已支付¥9.00`
-> normalizeNotificationText -> `微信支付: 已支付¥9.00`
-> hasPayableAmountSignal() 中 `Regex("已支付\s*[￥¥]\s*[\d.]+")` **命中**
-> needGroupEnrich = false
**SmartLedger 会直接用摘要里的 ¥9.00 记一笔，不追问「另外 10 条是什么」。**

**关键结论 3（推翻一个可能的假设）**：SmartLedger **不认为** `[N条]` = 未读数，也**不认为** = 交易聚合数。
它对 N 的语义**完全不做判断**，只把「出现 N条 字样」当作「可能被折叠、金额可能在别处」的弱信号。
**这是刻意回避，不是解决了。**

**关键结论 4**：`[N条]` 语义问题在 SmartLedger 源码里**同样没有答案**。
不要指望参考项目替 AutoLedger 回答「N 是未读数还是交易数」。仍需真实样本。

**关键结论 5（新发现的采集盲区）**：AutoLedger 采集版**没有记录 `notification.flags`**，
所以无法判断那条真实样本是否含 `FLAG_GROUP_SUMMARY`(0x200)。这是本轮发现的采集盲区，应补。

### 已确认事实：DedupHelper（SmartLedger 去重）

- 匹配字段：`amountCents` + `type` + `merchant` + `paymentMethod` + `transactionTime`。**`notificationKey` 只存不参与匹配**。
- 查询：一次 `dao.getByTimeRangeOnce(now - 120_000, now)`，内存 `find`。
- 时间窗三档：
  - 商户互相 `contains` -> **120s**（MERCHANT_WINDOW_MS）
  - 同渠道 **且** 双方商户皆空 -> **10s**（SAME_CHANNEL_NO_MERCHANT_MS）
  - 其余 -> **60s**（BASE_WINDOW_MS）
- 命中后**静默合并**：`mergeIfDuplicate()` 用 `update()` 把更具体的 paymentMethod
  （银行 > 银行卡 > 支付宝/微信/云闪付 > 抖音）和更长的 merchant 写回已有记录。
  **不提示用户，不标记疑似重复。**
- 源码注释自承风险：「同渠道、无商户：短窗，防止 30s 内两笔 ¥15 被误并」-> **作者已知会误杀连续同额消费**。
- **误杀风险（高）**：不同商户、无商户名、同金额、60s 内 -> 合并成 1 笔。
  AutoLedger 的微信通知**恰好全部无商户名**，paymentMethod 恒为「微信」-> 落入 10s 短窗，
  但 **10s 内两笔同额仍会被吞**。
- **漏判风险（中）**：跨渠道（微信 ¥9 + 银行卡 ¥9）因 type/merchant 不一致或超过 60s 会记成 2 笔。
- **设计问题**：去重用 `now - existing.transactionTime`，而 `now` 传入的是 **postTime**；
  若补全时用了子通知的 postTime，时间基准会跳。

### 已确认事实：PendingConfirmStore（SmartLedger 待确认）

- **纯进程内 ConcurrentHashMap，最多 20 条**，AtomicLong 发号。
- 字段：id, amount:Double, type, merchant, paymentMethod, notificationKey, transactionTime, reason, rawSnippet。
- 超 20 条按 id 丢弃最老的。**进程被杀即全部丢失**，不落库。
- ConfirmPaymentActivity 用 `EXTRA_PENDING_ID` 取。
- **这是 SmartLedger 的明显弱点，AutoLedger 不应照搬。**

### 已确认事实：Seamless 的解析与去重（对照）

**NotificationParser.parse(packageName, title, text, timestampMs): TransactionEntity?**
- 入口直接返回 **Room 实体**（不是中间模型）。只认两个包名：`com.eg.android.AlipayGphone`、`com.tencent.mm`，其余 return null。
- 文本只取 `android.title` + `android.text` 拼接，**不看 bigText / textLines / Messages**。
- 金额：`AMOUNT_REGEX_SYMBOL` = `[¥￥]\s*([0-9]+(?:\.[0-9]{1,2})?)` 优先，否则 `AMOUNT_REGEX_YUAN` = `([0-9]+(?:\.[0-9]{1,2})?)\s*元`。用 `find()` **只取第一个匹配**。
- 收支方向：INCOME_KEYWORDS 优先 -> EXPENSE_KEYWORDS -> `向\s*(?!你|您)(\S+?)\s*付款` -> **默认 EXPENSE**。
- 商户：7 条 MERCHANT_PATTERNS 顺序尝试，命中即用，校验长度 2..40 且非纯数字，否则返回 `""`。
- 分类：`CategoryClassifier.classify(merchant, full)` **直接写入 category 字段**。
- `note = "[自动抓取] " + full.take(80)` —— 把原文片段塞进 note 字段。
- 文件头注释声明样本来源：「调研自 v2ex / AutoAccountingOrg issues / CFANZ + 用户实测」—— **二手调研，非本机真实样本**。
- 文件头注释自承两条局限：① 微信扫码收款 2020 后不再发系统通知；② 支付宝转账入账通知不含金额，extractAmount 返回 null 整条丢弃 -> 需无障碍兜底。

**TransactionRepository.insertIfNotDuplicate(transaction, windowMs = 60_000L)**
- 查询 `dao.findRecentSameAmount(source, amountCents, windowStartMs = timestamp - 60s, windowEndMs = timestamp + 60s)`。
- **匹配字段只有 `source` + `amountCents`，不含 type / merchant / notificationKey。**
- **时间窗是 ±60 秒对称窗口**（前后各 60 秒）。
- 命中即 **return null 静默跳过**，不合并、不标记、不提示。

**TransactionEntity**
- `amountCents: Long` —— **以分为单位的 Long**。注释明写「金融领域标准：避免 Double 精度问题」。
- 字段：id / amountCents / type:String / category:String / merchant:String = "" / note:String = "" / source:String / account:String? / timestamp:Long。
- **无唯一索引、无 fingerprint、无 confidence、无 rawNotification、无 soft delete**。
- 枚举：TransactionType{EXPENSE,INCOME}；TransactionSource{MANUAL,ALIPAY,WECHAT,BANK_SMS,OTHER}；
  TransactionCategory{FOOD,TRANSPORT,SHOPPING,ENTERTAINMENT,HOUSING,UTILITIES,HEALTH,EDUCATION,SALARY,TRANSFER,OTHER}。
- **没有 REFUND / TRANSFER 交易类型**（TRANSFER 只是分类，不是交易类型）。

### 已确认事实：Seamless 监听器

- `PaymentNotificationListenerService.onNotificationPosted()` 极简：取 title/text -> parse -> insertIfNotDuplicate。
- **完全没有聚合通知处理、没有 activeNotifications、没有 groupKey、没有 bigText/textLines/Messages 提取。**
- **类内没有 onListenerConnected / onListenerDisconnected / 保活接线**。
- `NotificationListenerHelper.isEnabled()` 读 `enabled_notification_listeners`，判据 `startsWith("$packageName/")`。
- **隐私优点**：`if (BuildConfig.DEBUG)` 才打通知正文日志，release 不落 PII。
  SmartLedger 无此门控，`Log.d` 无条件打印金额/商户/正文 —— **不应学习 SmartLedger 这点**。

### 证据
| 结论 | 文件 | 类/函数 | 行 |
|---|---|---|---|
| [N条] 识别 | service/NotificationParser.kt | looksLikeGroupedSummary() | 426-431 |
| 剥离 [N条] 前缀 | service/NotificationParser.kt | normalizeNotificationText() | 468-490 |
| 组补全入口 | service/PaymentNotificationListener.kt | onNotificationPosted() | 148-165 |
| 组补全实现 | service/PaymentNotificationListener.kt | enrichPaymentTextFromGroup() | 487-545 |
| **只取一条子通知** | service/PaymentNotificationListener.kt | pickFrom() 内 return | 511-527 |
| summary 闸门 | service/PaymentNotificationListener.kt | onNotificationPosted() | 167-176 |
| 6 路文本提取 | service/PaymentNotificationListener.kt | extractNotificationText() | 413-478 |
| 三档去重窗 | service/DedupHelper.kt | findDuplicate() | 15-52 |
| 静默合并 | service/DedupHelper.kt | mergeIfDuplicate() | 54-80 |
| 待确认纯内存 | service/PendingConfirmStore.kt | 全文 | 1-70 |
| Seamless ±60s 去重 | data/repository/TransactionRepository.kt | insertIfNotDuplicate() | 47-60 |
| Seamless 金额 Long 分 | data/local/entity/TransactionEntity.kt | amountCents | 12 |
| Seamless 默认 EXPENSE | notification/NotificationParser.kt | parseCore() type 分支 | 95-103 |
| Seamless 只取 title/text | notification/PaymentNotificationListenerService.kt | onNotificationPosted() | 43-47 |

### 当前判断

**可借鉴（【A】，独立实现）**
1. `FLAG_GROUP_SUMMARY` 优先 + 文本正则兜底的**双判据**判断「是否被聚合」。
2. `[N条]` 前缀剥离的四种括号形态（`[2条]` / `［10条］` 全角 / `【10条】` / `(10条)`）+ 裸 `11条微信支付` 形态。
3. 全角数字转半角、`￥` 与 `＄` 统一为 `¥`、压缩空白的 `normalizeNotificationText`。
4. 6 路文本提取 + `addIfNew()` 互含去重（保留更长者）—— 比只读 `android.text` 稳健得多。
5. `activeNotifications` 两级匹配的**兜底思路**（同组优先，同包近期次之）。
6. 用**子通知的 postTime** 作为记账时间，而不是 `System.currentTimeMillis()`。
7. `isCreditProductPayment()`（白条/花呗/借呗/金条不记账）—— 思路可取。
8. `isPromotionalOrNonPayment()` 的**噪声词表**（营销/验证码/物流/额度/余额提醒）。
9. `hasStrongPaymentSignal()` 的「必须带确认动词，不能只因出现『微信支付』+『元』就放行」原则。
10. Seamless 的 `BuildConfig.DEBUG` 日志门控（release 不打 PII）。
11. Seamless 的 **amountCents: Long（分）** 存储思路（但实现有 bug，见下）。
12. 商户提取的「向(.+?)付款 且排除 向你/您」区分收入与支出的方向判断。

**不应照搬（【C】）**
1. `pickFrom()` **只取一条子通知** —— 结构性漏账。
2. `PendingConfirmStore` **纯内存** —— 进程死即丢。AutoLedger 待确认应落 Room。
3. DedupHelper **静默合并** —— 与 AutoLedger「推测不能伪装成事实」「不要静默误删真实账单」直接冲突。
4. 同包 **5 分钟任意子通知**回退 —— 可能把**别的交易**的金额安到这笔上。**误记金额比漏账更糟**。
5. 金额用 `Double`（`ParsedPayment.amount: Double`）—— AutoLedger 硬约束要求 BigDecimal，**禁止照搬**。
6. Seamless `parseCore()` **方向未知时默认 EXPENSE** —— 静默猜，违反 AutoLedger 原则。
7. Seamless `CategoryClassifier.classify()` 结果**直接当事实写入 category** —— 无「推测/已确认」之分，**正是 AutoLedger 明确反对的**。
8. Seamless `(amountYuan * 100).toLong()`：`amountYuan` 是 `Double?` 解析出来的，
   **`0.29 * 100 = 28.999...` 经 `toLong()` 截断成 28 分** —— 经典浮点截断 bug。
   用分存金额的**思路**对，**这个实现**是错的。AutoLedger 用 BigDecimal 字符串存储反而更安全。
9. SmartLedger 无条件 `Log.d` 打印金额/商户/正文（PII 落 logcat）。
10. SmartLedger 的 `REQUEST_INSTALL_PACKAGES` 自更新 + `INTERNET`。

**知识产权分类**：上述可借鉴项统一【A】；【C】项只研究思路边界，实现一行都不得复用。
整体项目 License 为 MIT（【B】），但默认仍走【A】独立实现。

**README 与源码不一致（本轮发现）**
- `SmartLedger-master\app\src\main\AndroidManifest.xml` L87 声明了 `.util.ListenerWakeReceiver`，
  但 `app\src\main\java\com\smartledger\util\` 目录下**没有** `ListenerWakeReceiver.kt`。
  同目录 `BootReceiver.kt` L10 的 KDoc 还写着「实际逻辑与 [com.smartledger.util.ListenerWakeReceiver] 一致」。
  -> **Manifest 声明了一个源码里不存在的组件**。已用 grep 全仓确认（只在 Manifest 与 BootReceiver 注释中出现）。
  后果：开机/解锁/NLS_WATCHDOG 广播到达时该 Receiver 无法实例化。
  记为**「宣称存在但源码缺失」**类发现。**禁止脑补其功能。**

### 尚未确认
- **`[N条]` 的 N 是未读数还是交易聚合数** —— 两参考项目源码**均未回答**。
- AutoLedger 真实样本那条通知的 `notification.flags` 是否含 `FLAG_GROUP_SUMMARY`(0x200) —— **采集版没记，属采集盲区**。
- `sbn.getNotification().group` 与 `groupKey` 在微信通知上的实际取值。
- SmartLedger `ParsedPayment.confidence` 如何判 UNCERTAIN、`merchant` 从哪来（merchantPatterns 已见 13 条正则，但 parse() 主体合并逻辑未逐行核对）。
- SmartLedger 保活四件套 `ListenerWatchdog` / `ListenerRebindScheduler` / `ListenerStatus` / `KeepAliveService` 的实现。
- SmartLedger `CategoryClassifier` 等价物 `SmartCategorizer` 的规则形态。
- Seamless `CategoryClassifier` 的 100+ 关键词如何组织。

### 下一步准确动作
1. 读取 `SmartLedger\service\NotificationParser.kt` 中 `fun parse(` 主体与 `ParsedPayment` 构造（约 L200-330 区间内 `identifyPaymentMethod` 之后），核对 merchant 提取与 confidence 判定。
2. 读取 `SmartLedger\util\ListenerWatchdog.kt` + `util\ListenerRebindScheduler.kt` + `service\ListenerStatus.kt` + `service\KeepAliveService.kt`，形成「后台存活」章节证据（P0 第 5 项）。
3. 读取 `SmartLedger\service\SmartCategorizer.kt` 与 `seamless\notification\CategoryClassifier.kt`，形成「分类与用户学习」章节（P1 第 7 项）。
4. 读取 `SmartLedger\data\db\entity\Transaction.kt` + `data\db\AppDatabase.kt`，核对金额类型与 schema（P1 第 9 项）。
5. 读取 `SmartLedger\util\CsvImporter.kt` / `CsvExporter.kt` / `BackupStorage.kt`，形成「导入导出」章节（P2 第 12 项）。
6. 每完成一块立即落盘本文件并刷新 `CLAUDE_HANDOFF.md`。

---

### 时间
2026-09-23 20:05

### 当前研究主题
P0 第 5 项：后台存活 / 保活 / 监听自愈（SmartLedger）+ 对条目 003 的一处更正

### 已读取文件
SmartLedger：
- service\ListenerStatus.kt（全文，约 320 行）
- util\ListenerWatchdog.kt（全文，含 ListenerWakeReceiver）
- util\ListenerRebindScheduler.kt（全文，含 ListenerRebindWorker）
- service\KeepAliveService.kt（全文）
- service\PackageReplacedReceiver.kt（全文）
- service\BootReceiver.kt（全文）
- service\PaymentNotificationListener.kt（onListenerConnected / onListenerDisconnected / onDestroy 三段）

### ⚠ 更正：条目 003 的一处判断不准确

条目 003「README 与源码不一致」中写：
> `AndroidManifest.xml` L87 声明了 `.util.ListenerWakeReceiver`，但 util 目录下没有 `ListenerWakeReceiver.kt`

**经重新检查，该判断不准确。** 真实情况：
- `SmartLedger\util\ListenerWatchdog.kt` 是**单文件双顶层类**：文件前半是 `object ListenerWatchdog`，
  后半是 `class ListenerWakeReceiver : BroadcastReceiver()`（同文件、同包 `com.smartledger.util`）。
- 因此 Manifest 的 `.util.ListenerWakeReceiver` **能正常解析**，不存在组件缺失。
- 我当时用 `find ... -name "*.kt"` 列目录后按文件名推断，**没有 grep 类名**，才漏判。
- 更正依据：`util\ListenerWatchdog.kt` 文件末尾 `class ListenerWakeReceiver`；`BootReceiver.kt` L10 的
  KDoc `[com.smartledger.util.ListenerWakeReceiver]` 指向的就是这个同文件类，注释是准确的。

> 保留 003 原文不删改，按规则在此记录更正。**这是「按文件名推断存在性」的教训：判断组件是否存在必须 grep 类名，不能只看文件名。**

### 已确认事实：SmartLedger 保活架构（五层）

```
第 1 层  KeepAliveService（前台服务，START_STICKY）
           |- startForeground(ID_KEEP_ALIVE, 常驻通知)
           |- API 34+ 显式 FOREGROUND_SERVICE_TYPE_SPECIAL_USE
           |- Handler 自调度 recoverRunnable：
           |    RECOVER_FAST_MS  = 12_000   未连上时
           |    RECOVER_SLOW_MS  = 120_000  已连接 / 权限未开时
           `- tickRecover() 升级策略（见下）

第 2 层  ListenerRebindScheduler（WorkManager PeriodicWork 15 分钟）
           `- ListenerRebindWorker.doWork()
                |- KeepAliveService.start + ensureListening
                |- 仍未连 -> forceReconnect(cooldownMs = 12 分钟)
                |- checkAndRecoverIfNeeded() 打应用内提示标
                `- ListenerWatchdog.schedule() 重新挂狗

第 3 层  ListenerWatchdog（AlarmManager setAndAllowWhileIdle，25 分钟，链式）
           |- ELAPSED_REALTIME_WAKEUP + allow-while-idle
           |- tick()：拉起 KeepAlive + ensureListening + refreshNotification + schedule(自己)
           `- 注释明写理由：「WorkManager 在国产机 Doze / 省电下经常被推迟，AlarmManager 更适合做兜底」

第 4 层  ListenerWakeReceiver（BroadcastReceiver）
           |- BOOT_COMPLETED / LOCKED_BOOT_COMPLETED / USER_PRESENT / NLS_WATCHDOG
           `- 触发 ListenerWatchdog.tick + ListenerRebindScheduler.schedule

第 5 层  PackageReplacedReceiver（MY_PACKAGE_REPLACED）
           `- 覆盖安装后 markNeedsRegrantAfterUpdate + checkAppUpdated
              + KeepAliveService.start + requestRebind(force=true)
```

**ListenerStatus 的关键设计（最值得 AutoLedger 借鉴的一段）**

1. **「设置里已勾选」与「binder 是否真正连着」严格分开**，两个状态各自独立存储/判断。
2. `isConnected(context)` **只信任本进程内 `AtomicBoolean binderConnected`，否则一律 return false**。
   源码注释原文：
   > 「进程被杀后 prefs 可能仍为 true，但 binder 已断 —— 此时不能仅凭 prefs 显示『正在自动记录』，否则会出现假运行。」
   **这正是 AutoLedger OPPO 真机「只有连接事件、没有通知」现象需要的判别思路。**
3. `markAliveFromNotification()`：**收到任意通知即证明 binder 已通**，用于自愈「假断开」文案，并取消「监听已断开」提醒。
4. `displayState()` 三态：`NEED_PERMISSION` / `CONNECTED` / `RECOVERING`，
   **只有 binder 确认后才显示「正在自动记录」，避免假阳性**。
5. `requestRebind(force)`：先 `ensureComponentEnabled()`（组件被误 disable 时恢复），
   再 `NotificationListenerService.requestRebind(cn)`。**不 disable/enable 组件**。
6. `forceReconnect()` **是最后手段**：`setComponentEnabledSetting(DISABLED)` → `Thread.sleep(400)` →
   `setComponentEnabledSetting(ENABLED)` → `Thread.sleep(200)` → `requestRebind`。
   **全局限流默认 30 分钟一次**（Worker 路径 12 分钟）。注释原文：
   > 「频繁 toggle 组件会在部分机型上导致监听永久失效。」
7. `checkAppUpdated()` / `markNeedsRegrantAfterUpdate()`：记录 versionCode，
   **「安装 / 覆盖更新后，系统会撤销通知使用权，应用无法静默恢复，必须用户重新打开一次」**。
8. `checkAndRecoverIfNeeded()` + `markPendingInAppPrompt(PROMPT_DISABLED / PROMPT_RECONNECT)`：
   **权限失效只打应用内提示标，不发系统通知骚扰用户**，等用户打开 App 再弹。
   （系统通知只在 `failStreak >= 10` 且未提醒过时发**一条**，连上后取消。）

**KeepAliveService.tickRecover() 升级策略**
- 权限未开 → 120s 慢巡检，`failStreak` 清零。
- 已连接 → 120s 慢巡检，**且故意不做周期性 requestRebind**。
  注释原文：「已连接：不要周期性 requestRebind，部分机型会把正常连接拆掉后无法自愈」。
- 未连接 → `failStreak++` + 每次 `requestRebind(force=true)` + 返回 12s 快巡检。
- `failStreak == 3`（约 36s）或 `failStreak > 3 && failStreak % 10 == 0` → 后台线程 `forceReconnect`。
- `failStreak >= 10`（约 2 分钟）且未提醒过 → 发**一条**「监听已断开」可点进 App 的提醒，之后不再重复。

### 已确认事实：国产 ROM 适配的真实情况

- **SmartLedger 源码里没有任何 MIUI / EMUI / ColorOS / OriginOS / HarmonyOS 分支代码。**
  用 `grep -rn "MIUI\|HyperOS\|EMUI\|ColorOS\|OriginOS\|Funtouch\|Harmony\|RomUtils\|Build.MANUFACTURER"` 全仓扫描，
  保活相关代码**零命中**。
- SmartLedger 的「国产 ROM 适配」= **通用策略**（AlarmManager 兜底 + WorkManager 巡检 + 前台服务 + 限流的强恢复），
  **不是按厂商分叉**。
- Seamless README 宣称「内置小米/华为/OPPO/vivo/三星/原生 6 家系统的具体设置路径」——
  这是**设置页里的引导文案**（`ui\screen\settings\SettingsScreen.kt`），不是代码级适配。
  → 记为「README 宣称的功能 = 用户引导文案，非技术适配」。本轮**尚未逐行核对** SettingsScreen 文案内容。

### 证据
| 结论 | 文件 | 类/函数 | 行/特征 |
|---|---|---|---|
| 只信任 binder 不信 prefs | service/ListenerStatus.kt | isConnected() | 注释「否则会出现假运行」 |
| 三态展示 | service/ListenerStatus.kt | displayState() | NEED_PERMISSION/CONNECTED/RECOVERING |
| 强恢复限流 30 分钟 | service/ListenerStatus.kt | forceReconnect(cooldownMs) | 默认 30*60*1000L |
| 组件 disable/enable 翻转 | service/ListenerStatus.kt | forceReconnect() | sleep 400 + sleep 200 |
| 覆盖更新后权限被撤销 | service/ListenerStatus.kt | checkAppUpdated() | 注释「必须用户重新打开一次」 |
| AlarmManager 25 分钟链式 | util/ListenerWatchdog.kt | schedule() / tick() | INTERVAL_MS = 25*60*1000L |
| WorkManager 15 分钟 | util/ListenerRebindScheduler.kt | schedule() | PeriodicWorkRequestBuilder 15 MINUTES |
| 前台服务 SPECIAL_USE | service/KeepAliveService.kt | promoteForeground() | API 34+ 显式 type |
| 12s/120s 双速巡检 | service/KeepAliveService.kt | tickRecover() | RECOVER_FAST/SLOW_MS |
| 已连接不做周期 rebind | service/KeepAliveService.kt | tickRecover() | 注释「会把正常连接拆掉」 |
| 覆盖安装恢复 | service/PackageReplacedReceiver.kt | onReceive() | MY_PACKAGE_REPLACED |
| ListenerWakeReceiver 真实存在 | util/ListenerWatchdog.kt | 文件末尾 class | 单文件双顶层类 |

### 当前判断

**适合 AutoLedger 借鉴（【A】，独立实现）—— 保活这块是本轮最高价值的可借鉴集合**

1. **「设置已勾选」与「binder 真连着」必须是两个状态**，UI 只在 binder 确认后才宣称「正在自动记录」。
   AutoLedger 现状（0.2.1）已经改成「不再把授权状态直接宣称为正在接收」，方向一致，但**可以更进一步**：
   加一个进程内 `AtomicBoolean`，`onListenerConnected`/`onNotificationPosted` 置位，`isConnected` 只信它。
2. **`markAliveFromNotification()` 自愈假断开**：收到任意通知就证明链路活着。实现成本极低，收益高。
3. **三态展示**（需授权 / 正在记录 / 正在恢复）比两态诚实。
4. **`NotificationListenerService.requestRebind(cn)` 是首选恢复手段**，不要一上来就 disable/enable 组件。
5. **`ensureComponentEnabled()`**：组件被误 disable 时先恢复再 rebind。
6. **`forceReconnect` 必须限流**（30 分钟级），且**只作最后手段** —— 作者注释明确警告「频繁 toggle 组件会导致永久失效」。
7. **已连接时不做周期性 requestRebind** —— 反直觉但是对的，周期 rebind 会把好连接弄断。
8. **AlarmManager `setAndAllowWhileIdle` + 链式自安排**做兜底，WorkManager 做巡检 —— 两套机制互补。
   理由（作者原话）：WorkManager 在国产机 Doze/省电下经常被推迟。
9. **`MY_PACKAGE_REPLACED` 处理覆盖安装**，并显式告知用户「更新后需重新授予通知使用权」。这是 Android 平台硬限制。
10. **最小骚扰**：权限失效只打应用内提示标（`nls_pending_in_app_prompt`），不发系统通知；
    系统通知只在持续失败约 2 分钟后发**一条**，恢复即取消。
11. **`isNotificationListenerAccessGranted(cn)`（API 27+）优先于解析 `enabled_notification_listeners` 字符串**，
    回退判据比 Seamless 的 `startsWith("$packageName/")` 更严格（核对到具体组件名三种写法）。

**不应照搬（【C】）**
1. `forceReconnect()` 里 `Thread.sleep(400)` / `Thread.sleep(200)` **在调用线程上睡眠**，
   `ListenerStatus.checkAndRecoverIfNeeded()` 里还有 `Thread.sleep(2500)` —— 
   `ListenerRebindWorker.doWork()` 会同步阻塞。虽然 KeepAlive 那条路径用了后台 `Thread{}`，
   但整体是「靠 sleep 等系统消化」的脆弱做法。AutoLedger 若要做，应用 `delay()` + 明确的协程上下文。
2. **两套定时机制 + 一个前台服务 + 两个 Receiver**的组合偏重。
   AutoLedger 原则是「最小权限 + 最少骚扰」，**第一版不必五层全上**。
   建议先做：① 前台服务（可关）② 一套定时巡检（WorkManager **或** AlarmManager，先选一个）
   ③ `MY_PACKAGE_REPLACED` 提示。AlarmManager 兜底可留到真机证实 WorkManager 被推迟之后再加。
3. `KeepAliveService` **无法被用户关闭常驻通知**（`buildKeepAlive` 常驻），
   Seamless 反而是**默认关闭、用户可开**。AutoLedger 应学 Seamless 这点：**保活通知默认关，让用户自己选**。
4. 三层常驻（前台服务 + WorkManager 15min + AlarmManager 25min）对电量有持续成本，
   而 AutoLedger 尚未在真机证明监听会被杀 —— **在没有证据之前上全套属于过度保活**。

**「必要措施」vs「过度保活」的分界（回答本轮第 21 节问题 14/15）**

必要（AutoLedger 应做）：
- `onListenerDisconnected` → `requestRebind`（带延迟，避免立刻重连拆组件）
- `MY_PACKAGE_REPLACED` → 提示用户重新授权（平台硬限制，不提示就是「静默失效」）
- 进程内 binder 连接态 + 通知到达自愈
- 一套低频巡检（建议 WorkManager 15–30 分钟）
- 三态诚实展示 + 应用内提示（不发通知骚扰）

过度（AutoLedger 暂不做，除非真机证实需要）：
- disable/enable 组件翻转式强恢复
- AlarmManager + WorkManager 双定时叠加
- 强制前台服务常驻（应可关）
- 开机自启 + 解锁自启 + 定时狗三路 Receiver 齐上
- 请求忽略电池优化（`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`）
- 国产 ROM 白名单引导可做**文案**，但不要为了它申请任何新权限

### 尚未确认
- Seamless 的 `KeepAliveService` 实现（默认关闭 / 常驻通知 / foregroundServiceType=dataSync）细节未读。
- Seamless `SettingsScreen` 里 6 家国产 ROM 引导文案的具体内容与准确度（README 宣称，本轮未逐行核对）。
- SmartLedger `NotificationStyle.buildKeepAlive()` 通知是否可被用户划掉、是否 `setOngoing`。
- 上述保活组合在真实国产 ROM 上的实际效果 —— **两个项目都没有附实测数据**，只有代码与 README 宣称。

### 下一步准确动作
1. 读取 `seamless-bookkeeping-main\app\src\main\java\com\bookkeeping\app\notification\KeepAliveService.kt` 全文，
   确认 `startForeground` 的 type、常驻通知是否 `setOngoing`、是否用户可关、是否 `START_STICKY`。
2. 读取 `seamless-bookkeeping-main\app\src\main\java\com\bookkeeping\app\ui\screen\settings\SettingsScreen.kt`，
   用 `grep -n "小米\|华为\|OPPO\|vivo\|三星\|自启动\|电池"` 定位国产 ROM 引导文案，核对 6 家路径是否真实存在。
3. 读取 `SmartLedger\util\NotificationStyle.kt` 的 `buildKeepAlive()` / `notifyListenerDown()` / `notifyNeedsConfirm()`，
   核对通知形态（是否 ongoing、是否可点、是否可关）。
4. 完成后写条目 005（分类与用户学习）：`SmartLedger\service\SmartCategorizer.kt` 与
   `seamless\notification\CategoryClassifier.kt` 已读完，**结论尚未落盘**，优先补。

---

### 时间
2026-09-23 20:20

### 当前研究主题
P1 第 7 项：分类与用户学习（SmartLedger `SmartCategorizer` / Seamless `CategoryClassifier`）

### 已读取文件
SmartLedger：
- service\SmartCategorizer.kt（全文）
- service\PaymentNotificationListener.kt（saveAutoTransaction 中的调用点）

Seamless：
- notification\CategoryClassifier.kt（全文）
- notification\NotificationParser.kt（parseCore 中的调用点）

### 已确认事实：SmartCategorizer（SmartLedger）

**规则形态**：`private data class CategoryRule(categoryName: String, keywords: List<String>)`，
匹配函数 `matches(text)` = `keywords.any { text.contains(it.lowercase()) }` —— **纯子串包含，无权重、无顺序语义**。
共 **9 组** CategoryRule：餐饮 / 交通 / 购物 / 娱乐 / 居住 / 医疗 / 教育 / 通讯 / 服饰（服饰映射到「购物」）。
另有 `paymentMethodHints: Map<String,String>` 8 条（滴滴出行→交通、美团外卖→餐饮 …）。

**优先级（`categorize()` 四级，代码注释自标 0/1/2/3）**
```
0. merchantOverrideMap[merchant]          用户手动改过的「商户 -> categoryId」覆盖（最高）
1. categoryRules 关键词匹配（只匹配 merchant + note，lowercase）
2. paymentMethodHints（只匹配 paymentMethod）
3. 兜底返回「其他」分类的 id
```

**学习机制**
- `saveMerchantCategory(context, merchant, categoryId)`：UI 层在**用户手动改分类后**调用。
- 存储：`SharedPreferences("smart_ledger")`，key = `merchant_cat_<商户名>`，value = `categoryId: Long`。
- `init(context)` 启动时全量读入内存 `merchantOverrideMap`。
- **学习是「商户名 → 分类」一对一覆盖**，不是模式学习。
- **没有显式「学习」开关** —— 用户只要改过分类就自动记住。**这是隐式学习。**
- `merchantOverrideMap` 是 `mutableMapOf`，**非线程安全**；`init()` 里 `clear()` 后 putAll，
  与 `saveMerchantCategory()` 并发写有竞态风险。

**置信度 / 推测态**
- **完全没有。** `categorize()` 直接返回 `categoryId: Long?`，`saveAutoTransaction()` 直接写入
  `Transaction(categoryId = categoryId, ...)`。**分类结果被当成事实落库**，无 confidence、无 provenance、无「推测/已确认」区分。

**一处做得好的细节（值得记）**
- `categorize()` 注释原文：「关键词只匹配商户/备注，**不要把「微信/支付宝/抖音」等支付渠道拼进去**」，
  实现 `text = merchant + note`（不含 paymentMethod）。作者明确意识到渠道名会污染关键词匹配。

### 已确认事实：CategoryClassifier（Seamless）

**规则形态**：`RULES: List<Pair<List<String>, TransactionCategory>>`，**顺序敏感，命中第一个关键词即返回**，
全不命中返回 `TransactionCategory.OTHER`。
共 10 组：工资(SALARY) / 餐饮 / 交通 / 购物 / 娱乐 / 住房 / 水电 / 医疗 / 教育 / 转账。
注释明写「顺序敏感：更明确的规则放前面（如"工资到账"应该早于通用的"到账"）」。

**输入**：`classify(merchant, contextText)` → `haystack = "$merchant $contextText"`，
**把通知全文一起喂进去**（`NotificationParser.parseCore` 传的是 `full` = title + text）。

**学习机制**
- **没有实现。** 文件头注释原文：「后续可演进为：用户手动改分类后记住"商户→分类"映射，下次自动用。」
  → 这是**愿望式注释，不是功能**。本轮已核实：全项目无 `saveMerchantCategory` 类似调用。

**置信度 / 推测态**
- **完全没有。** `parseCore()` 里 `val category = CategoryClassifier.classify(merchant, full)`，
  直接 `TransactionEntity(category = category.name, ...)` —— **当事实写入**。

### 证据
| 结论 | 文件 | 类/函数 | 行/特征 |
|---|---|---|---|
| 四级优先级 | service/SmartCategorizer.kt | categorize() | 注释自标 0/1/2/3 |
| 隐式学习 | service/SmartCategorizer.kt | saveMerchantCategory() | SharedPreferences `merchant_cat_` |
| 不学渠道名 | service/SmartCategorizer.kt | categorize() | 注释「不要把支付渠道拼进去」 |
| 无置信度 | service/SmartCategorizer.kt | categorize() 返回 Long? | 直接落库 |
| 非线程安全 | service/SmartCategorizer.kt | merchantOverrideMap | `mutableMapOf` |
| 顺序敏感首中即返 | notification/CategoryClassifier.kt | classify() | for + return |
| 喂入通知全文 | notification/CategoryClassifier.kt | classify(merchant, contextText) | haystack 拼接 |
| 学习未实现 | notification/CategoryClassifier.kt | 文件头注释 | 「后续可演进为」 |

### 当前判断

**回答本轮第 19 节的 18 个子问题（只列有源码依据的）**

| # | 问题 | SmartLedger | Seamless |
|---|---|---|---|
| 1 | 分类依据 | 商户关键词 + 备注关键词 + 支付方式提示 | 商户 + **通知全文** 关键词 |
| 2 | merchant keyword | ✅ 9 组 | ✅ 10 组 |
| 3 | amount | ❌ 不用 | ❌ 不用 |
| 4 | time | ❌ 不用 | ❌ 不用 |
| 5 | weekday | ❌ 不用 | ❌ 不用 |
| 6 | payment source | 🟡 仅作 paymentMethodHints 二级 | ❌ 不用 |
| 7 | historical transaction | 🟡 仅「商户→分类」覆盖表 | ❌ 无 |
| 8 | user rule | 🟡 隐式（改过就存） | ❌ 无 |
| 9 | built-in rule | ✅ 硬编码 | ✅ 硬编码 |
| 10 | AI | ❌ 无 | ❌ 无 |
| 11 | 分类优先级 | 覆盖 > 关键词 > 支付方式 > 其他 | 关键词组顺序，首中即返 |
| 12 | 改分类后是否学习 | ✅ 自动（隐式） | ❌ 否 |
| 13 | 自动学习还是显式 | **自动 / 隐式**，无开关 | 不学习 |
| 14 | 学习规则可查看 | ❌ 无 UI（存 SharedPreferences） | 不适用 |
| 15 | 学习规则可删除 | ❌ **无删除入口** | 不适用 |
| 16 | 自动分类当「正确分类」？ | **是**（直接写 categoryId） | **是**（直接写 category.name） |
| 17 | 区分推测 / 已确认？ | **否** | **否** |
| 18 | 分类错误如何纠正 | 手动改 → 自动覆盖商户映射 | 手动改当笔，**不学习** |

**结论：哪里更成熟 / AutoLedger 哪里更合理**

- **SmartLedger 更成熟的地方**：① 四级优先级（用户覆盖 > 规则 > 渠道提示 > 兜底）结构清晰；
  ② `saveMerchantCategory` 的「商户→分类」覆盖表是**最朴素但有效的个性化**；③ 兜底永远返回「其他」，不会返回 null 卡住。
- **Seamless 更成熟的地方**：① 规则**顺序敏感**并写明理由（工资到账先于通用到账），避免规则打架；
  ② 把**通知全文**喂进分类器（不只商户名）—— 在「通知无商户名」的现实下这是唯一还能工作的输入源。
- **AutoLedger 当前反而更谨慎、更合理的地方（重要）**：
  1. **推断不伪装成事实** —— 两项目都把自动分类直接当事实落库，AutoLedger 有「未分类/推测/规则推测/已确认/旧版待复核」五态。
  2. **显式勾选学习** —— SmartLedger 是隐式学习（改过就记），且**无法查看、无法删除**，用户会被动地积累错误规则；
     AutoLedger 要求用户明确勾选「学习」才生成规则，且规则可查看可删除（第 18 节）。
  3. **AutoLedger 用「金额 + 时段」而不是「商户关键词」** —— 这是在「微信通知无商户名」实测事实下的正确退化。
     两项目的分类器**都建立在「商户名拿得到」这个前提上**，这个前提对微信支付通知**已被 AutoLedger 真机证伪**。
     → **这是本轮最重要的判断之一：参考项目的分类器对 AutoLedger 的微信场景基本失效。**
  4. Seamless 用「通知全文」做关键词匹配，在 AutoLedger 的真实样本上会退化成匹配「微信支付」这种无信息量的词。

**适合借鉴（【A】）**
1. SmartLedger 的四级优先级结构（用户覆盖 > 历史规则 > 内置启发式 > 兜底）—— AutoLedger 第 17 节原有设计已含此结构，可保留。
2. Seamless 的**规则顺序敏感** + 显式注释「更明确的规则放前面」。AutoLedger 的启发式规则表应同样标注优先级。
3. Seamless 的「把上下文文本喂进分类器」思路 —— 但 AutoLedger 的上下文应是**金额/时段/星期/频率**，不是关键词。
4. SmartCategorizer「不要把支付渠道拼进关键词 haystack」的细节。
5. 兜底永远给一个「其他/未分类」而不是 null。

**不应借鉴（【C】）**
1. **把自动分类当事实落库**（两项目通病）—— 直接违反 AutoLedger 核心原则。
2. **隐式学习且不可查看不可删除**（SmartLedger）。
3. `merchantOverrideMap` 用非线程安全的 `mutableMapOf`。
4. 依赖「商户关键词」作为主判据 —— **对 AutoLedger 的微信场景已被真机证伪**。

### 尚未确认
- SmartCategorizer 的 `init(context)` 由谁调用（Application 还是首次使用）？未追。
- 用户改分类时 UI 层调用 `saveMerchantCategory` 的具体位置（`ui\record\RecordViewModel` 或账单编辑处）？未追。
- 两项目的内置关键词表是否有重叠/互相抄的痕迹（两边「餐饮/交通/购物」的词表高度相似，但均为 MIT，无合规问题）。
- AutoLedger 的「金额 + 时段」规则在真实多笔数据下的准确率 —— **双方都无法回答，需真机数据**。

### 下一步准确动作
1. 读取 `SmartLedger\data\db\entity\Transaction.kt` 与 `data\db\AppDatabase.kt` 与 `data\db\dao\TransactionDao.kt`，
   确认：金额类型（预期 `Double`，与 AutoLedger `BigDecimal` 冲突）、时间字段、unique index、version、migration、
   是否有 rawNotification / confidence / softDelete。→ 写条目 006（Room 与数据模型，P1 第 9 项）。
2. 读取 `SmartLedger\ConfirmPaymentActivity.kt`，补全「待确认」交互（P1 第 8 项收尾）。
3. 读取 `SmartLedger\util\CsvImporter.kt` / `CsvExporter.kt` / `BackupStorage.kt` / `AutoBackupScheduler.kt`，
   → 写条目 007（导入导出备份，P2 第 12 项），并顺带确认「官方账单导入 / 自动对账」是否存在（P2 第 13 项）。
4. 读取 `seamless\notification\KeepAliveService.kt` + `SmartLedger\util\NotificationStyle.kt` 关键函数，
   补齐条目 004 的未确认项。

---

### 时间
2026-09-23 20:45

### 当前研究主题
P1 第 9 项 Room/数据模型；P2 第 12/13 项 导入导出与自动对账；补条目 004 未确认项（1/3）

### 已读取文件
SmartLedger：data\db\entity\Transaction.kt / Category.kt / Budget.kt / CategoryBudget.kt、
data\db\AppDatabase.kt、data\db\dao\TransactionDao.kt、util\CurrencyUtil.kt、
util\CsvImporter.kt、util\CsvExporter.kt(前80)、util\BackupStorage.kt(前100)、util\AutoBackupScheduler.kt、
ConfirmPaymentActivity.kt、util\NotificationStyle.kt(关键函数签名)
Seamless：notification\KeepAliveService.kt、data\local\entity\TransactionEntity.kt、
data\local\dao\TransactionDao.kt、data\local\BookkeepingDatabase.kt、notification\SmsParser.kt(前60)

### 已确认事实：SmartLedger 数据模型
Transaction（表 transactions）
- **amount: Double** —— 与 AutoLedger 硬约束（BigDecimal、落库不经 Float/Double）直接冲突
- type: String("expense"/"income")；categoryId: Long? **ForeignKey->Category.id, onDelete=SET_NULL**
- merchant: String? / paymentMethod: String? / note: String? / source: String("auto"/"manual")
- notificationKey: String? / transactionTime: Long / createdAt: Long
- indices = Index("categoryId")、Index("transactionTime")、Index("notificationKey")
  **三个都是普通索引，无 unique**
Category（categories）：id/name/icon/color:Long/type/sortOrder/isDefault
Budget（budgets）：yearMonth / totalIncomeTarget: Double? / totalExpenseLimit: Double?
CategoryBudget（category_budgets）：budgetId / categoryId / amountLimit: **Double**，
双外键 CASCADE 到 Budget 与 Category
AppDatabase：**version=1，exportSchema=false，无任何 Migration**。
DatabaseCallback.onCreate 协程 populateDefaultCategories() 灌 15 条默认分类（10 支出 + 5 收入）
TransactionDao：
- getByNotificationKey(key): Transaction? **存在但 DedupHelper 全程未调用**
- **汇总走 SQL SUM(amount) 返回 Flow<Double>**（getExpenseSum / getIncomeSum /
  getExpenseByCategory / getExpenseGroupByCategory）→ Double 累加 + SQL 求和双重浮点风险
CurrencyUtil.toCents = (amount * 100.0).roundToLong()，
注释「避免 (19.99 * 100).toLong() == 1998 的浮点误差」→ **SmartLedger 避开了 Seamless 的截断 bug**

### 已确认事实：Seamless 数据模型
TransactionEntity（transactions）：amountCents: Long / type / category / merchant="" / note="" /
source / account: String? / timestamp: Long
- **无外键、无索引、无唯一约束**
BookkeepingDatabase：**version=1，exportSchema=false，无 Migration**，
注释自承「不导出 schema 文件；正式上线建议开」
TransactionDao.insert 用 **OnConflictStrategy.REPLACE**（SQLite 语义 DELETE+INSERT，加外键后会级联删除）
汇总走 SUM(amountCents) 返回 Flow<Long> → **Long 求和正确**（优于 SmartLedger 的 SUM(amount):Flow<Double>）
findRecentSameAmount(source, amountCents, windowStartMs, windowEndMs) LIMIT 1 —— **只匹配 source+amountCents**

### 已确认事实：导入/导出/备份（SmartLedger）
CsvExporter：写 CSV，开头 **\uFEFF（UTF-8 BOM）**，表头固定
「日期,时间,类型,金额,分类,商户,支付方式,备注,来源」。可按月 / 按时间区间导出。
CsvImporter：
- 3 个入口：按文件名从备份目录恢复 / 从 BackupStorage.Entry 恢复 / **从 SAF Uri 恢复**
- removePrefix("﻿") 去 BOM；首行含「日期」或「金额」当表头跳过
- parseCsvLine() 手写引号状态机（" 翻转 inQuotes）
- 字段映射 [0]日期 [1]时间 [2]类型 [3]金额 [4]分类 [5]商户 [6]支付方式 [7]备注 [8]来源，至少 7 列
- 时间由 yyyy-MM-dd + HH:mm:ss 拼 Calendar；**解析失败静默回退 System.currentTimeMillis()**
- **导入去重**：getByTimeRangeOnce(dateTime-1000, dateTime+1000) **±1 秒**窗内匹配
  amountCents 相同 && type 相同 && merchant 字符串完全相同，命中则静默 return@forEach
- 分类映射 "$typeEn:$categoryName"，找不到回退 "$typeEn:其他"
- source："自动"->auto 否则 manual
- **逐行 catch (_: Exception) {} 静默吞异常，不报告用户**
BackupStorage：优先写 **MediaStore Downloads/SmartLedger**（IS_PENDING 两阶段提交），
失败回退 Documents/Downloads/应用私有目录。注释「**卸载后仍可扫描恢复**」。同名先删旧。
AutoBackupScheduler：WorkManager **每 7 天** PeriodicWork，setRequiresBatteryNotLow(true)，
ExistingPeriodicWorkPolicy.KEEP。

### 已确认事实：官方账单导入 / 自动对账（P2 第 13 项）
**两项目都没有官方账单导入，也都没有自动对账。**
- 全仓 `grep -rni "对账|账单导入|微信账单|支付宝账单|reconcile|bill.*import"` **零命中**。
- SmartLedger 的 CsvImporter **只认自己导出的 CSV 格式**，不是微信/支付宝官方账单列格式。
- Seamless **完全没有导入功能**（全项目无 Importer 类）。
- **因此「实时通知 + 官方账单导入 + 自动对账」是 AutoLedger 可做的真实差异化，两项目都没占坑。**

### 已确认事实：补条目 004 未确认项 + 新发现
Seamless KeepAliveService：**纯「占位」服务，自身不做业务**。注释「它只是『占位』，让系统认为
app 处于活跃状态、保留 app 进程」。startForeground(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC)(API29+)，
START_STICKY。常驻通知 setOngoing(true)+PRIORITY_LOW+CATEGORY_SERVICE+setShowWhen(false)，
channel IMPORTANCE_LOW+setShowBadge(false)。**用户划不掉**。**默认关闭，用户在设置页主动开启**。
**完全没有重连 / requestRebind / 巡检逻辑** —— 保活自愈能力不如 SmartLedger。
NotificationStyle 通知 ID 分段：ID_FLOATING=1001 / ID_KEEP_ALIVE=1002 / ID_LISTENER_DOWN=1003 /
ID_PAYMENT_BASE=2001(+transactionId) / ID_CONFIRM_BASE=3001(+pendingId)。
buildKeepAlive() **setOngoing(true)**（用户划不掉）。
ConfirmPaymentActivity（待确认交互）：
- AlertDialog 样式，标题「请确认这笔账单」，副标题 = paymentMethod + " · " + uncertainReason
- 可改：**收支类型 FilterChip（支出/收入）** + **金额 OutlinedTextField（正则 ^\d{0,9}(\.\d{0,2})?$ 校验）**
  + **商户（可选，take(40)）**；下方展示 pending.rawSnippet 通知原文片段
- 「计入账单」/「忽略」两个按钮；**onDismissRequest = dismissIgnore()**（点外部 = 忽略）
- 确认后 saveConfirmed()：**仍走 DedupHelper 去重** -> 命中则 mergeIfDuplicate 并 return true
  （**用户刚确认的账可能被静默并进旧账**）-> 否则 SmartCategorizer.categorize 后 insert
- note = "确认入账：" + reason；source="auto"
- pendingId 取不到时 Toast「确认信息已失效」并 finish() —— **印证 PendingConfirmStore 纯内存会丢**
Budget/CategoryBudget 金额也是 Double。

**新发现（重要，Seamless 内部不一致）**：
`SmsParser` 文件头明写设计原则「**不能确定收支方向的短信跳过**（避免把验证码、广告短信误入库）」，
但 `NotificationParser.parseCore()` 方向未知时**默认 EXPENSE**。
→ **同一个项目内两条通道对「不确定」的处理相反**：短信通道谨慎，通知通道激进。
这是「不建议学习」的典型：**不确定时的策略必须全链路一致**。
SmsParser 其他值得记的细节：BANK_NAMES 用 LinkedHashMap 且**长名在前**（注释「避免『工行』命中前
『工商银行』没匹配上」）；金额正则**强制带「元」**（避免误匹配日期数字）；CARD_NO_REGEX 尾号\s*(\d{4})。

### 证据
| 结论 | 文件 | 位置 |
|---|---|---|
| amount: Double | data/db/entity/Transaction.kt | 字段声明 |
| 无 unique 索引 | data/db/entity/Transaction.kt | indices = [Index x3] |
| getByNotificationKey 未被去重用 | data/db/dao/TransactionDao.kt | DedupHelper 无调用 |
| SQL SUM -> Flow<Double> | data/db/dao/TransactionDao.kt | getExpenseSum() |
| roundToLong 防浮点 | util/CurrencyUtil.kt | toCents() 注释 |
| version=1 无迁移 | data/db/AppDatabase.kt | @Database |
| 导入 ±1s 静默跳过 | util/CsvImporter.kt | restoreFromReader() |
| 导入吞异常 | util/CsvImporter.kt | catch (_: Exception) {} |
| UTF-8 BOM 处理 | util/CsvImporter.kt + CsvExporter.kt | \uFEFF |
| 备份写公共下载 | util/BackupStorage.kt | writeCsv() |
| 每周自动备份 | util/AutoBackupScheduler.kt | PeriodicWork 7 DAYS |
| 无对账/官方账单导入 | 两项目全仓 | grep 零命中 |
| Seamless SUM(Long) 正确 | data/local/dao/TransactionDao.kt | observeTotalExpenseBetween() |
| Seamless REPLACE 危险 | data/local/dao/TransactionDao.kt | insert() |
| Seamless 保活占位且默认关 | notification/KeepAliveService.kt | 类注释 |
| 确认后仍走静默去重 | ConfirmPaymentActivity.kt | saveConfirmed() |
| SmsParser 不确定则跳过 | notification/SmsParser.kt | 文件头设计原则 |
| NotificationParser 默认 EXPENSE | notification/NotificationParser.kt | parseCore() type 分支 |

### 当前判断（Room / 导入导出 / 待确认）

**值得借鉴【A】**
1. Seamless 的 SUM(Long) 整数求和思路 —— AutoLedger 保持 BigDecimal 字符串 + Kotlin 累加更安全，**不为此改 schema**
2. SmartLedger CurrencyUtil.toCents 的 roundToLong() 防浮点截断意识（注释写明失败案例）
3. SmartLedger **Category 独立表 + 外键 SET_NULL** —— 分类可改名/删除不破坏账单（AutoLedger 现为内联，改名会割裂历史）
4. CsvImporter 的 **UTF-8 BOM 处理**（导出写 \uFEFF、导入 removePrefix）—— 中文 CSV 必备
5. parseCsvLine() 的**引号状态机**（字段内逗号）
6. BackupStorage 写 MediaStore 公共下载 + IS_PENDING 两阶段 + 同名先删旧 —— 卸载后仍可恢复
7. 每周自动备份 + setRequiresBatteryNotLow(true) 约束
8. Seamless 保活通知低打扰形态：IMPORTANCE_LOW + setShowBadge(false) + setShowWhen(false) + CATEGORY_SERVICE
9. **Seamless 保活默认关闭、用户主动开启** —— 比 SmartLedger 自动常驻更符合 AutoLedger「最少骚扰」
10. SmsParser「**不能确定就跳过**」原则（比 NotificationParser 的默认 EXPENSE 正确）
11. SmsParser 银行名表 **长名在前** 的有序 Map 设计
12. ConfirmPaymentActivity **在确认页同时可改 收支类型 / 金额 / 商户**，并展示通知原文片段（可解释性好）

**不应借鉴【C】**
1. amount: Double（SmartLedger）
2. SQL SUM(amount) -> Flow<Double>（SmartLedger）
3. OnConflictStrategy.REPLACE（Seamless insert）
4. **导入静默跳过重复、静默吞异常、时间解析失败静默回退 currentTimeMillis**（CsvImporter）
   —— 与 AutoLedger「不静默产生错误数据」冲突。AutoLedger 做导入**必须返回逐行结果报告**（成功/跳过/失败+原因）
5. **无 unique 索引**（两项目）—— 去重全靠应用层时间窗。AutoLedger 的 fingerprint 唯一索引是对的
6. **exportSchema=false 且无 Migration**（两项目）—— 都踩在 AutoLedger 已解决的坑上（PROJECT_CONTEXT 第 11 节第 2 条）
7. PendingConfirmStore 纯内存（进程死即丢，ConfirmPaymentActivity 已出现「确认信息已失效」分支）
8. **确认后仍走静默去重合并** —— 用户明确确认的账被并进旧账，等于否定了用户的确认动作
9. Seamless 同项目内「不确定」策略不一致（短信跳过 vs 通知默认 EXPENSE）
10. 外键 SET_NULL 的静默降级（删分类 -> 账单变未分类）—— 若采用必须在 UI 显式提示

### 尚未确认
- SmartLedger Budget/CategoryBudget 的预算逻辑与 UI（P2 优先级低）
- Seamless SettingsScreen 六家国产 ROM 引导文案具体内容（README 宣称，未逐行核对）
- 两项目统计页/UI 细节（P2 第 15 项，可在最终报告标注「未逐行核对」）
- SmartLedger `FloatingWindowService` 悬浮窗确认的实现（AutoLedger 明确不要悬浮窗，故不深挖）

### 下一步准确动作
1. 建立**三项目功能矩阵**（本轮第 14 节），AutoLedger 侧以 PROJECT_CONTEXT 第 2/3 节为准。
2. 撰写最终报告 `SmartLedger与Seamless参考研究.md`（27 节结构），**分块落盘防截断**。
3. 报告完成前不改 AutoLedger 源码。
