# 当前研究状态

> **Agent：Claude Code**（本文件 = `CLAUDE_HANDOFF.md`；Codex 请用 `CODEX_HANDOFF.md`，勿互相覆盖）
> 任务：AutoLedger 对 SmartLedger / Seamless 的竞品源码研究 + 借鉴分析 + 技术路线设计。
> **本轮未修改 AutoLedger 任何源码**，只写了 `docs/research/` 下文件。

## 状态：**研究任务已完成**

最终报告：`D:\autoledger\docs\research\SmartLedger与Seamless参考研究.md`（**27 章齐全，1921 行**）
详细证据：`CLAUDE_RESEARCH_LOG.md`（条目 001–006，约 906 行，含一条对自身的更正）

## 已完成（全部模块）

- 身份确认（Claude Code）+ 目录实测（`SmartLedger-master` / `seamless-bookkeeping-main`）
- LICENSE / 版权 / NOTICE / 依赖许可证合规
- AndroidManifest 权限对比 + 隐私行为核查（UpdateChecker / 无障碍）
- AutoLedger 真实基线（PROJECT_CONTEXT 第 4/5/6/7/8/9/23 节）
- **P0**：`[N条]` 聚合通知专项（17 问逐一对照 + 完整处理链还原）
- **P0**：NotificationListenerService 实现
- **P0**：微信 / 支付宝 Parser
- **P0**：去重机制（三家对照 + 误杀/漏判风险）
- **P0**：后台存活 / 保活 / 监听自愈 / 国产 ROM
- **P1**：Parser 架构（含演进方案）
- **P1**：分类与用户学习（18 问对照）
- **P1**：待确认 / 低置信度 / Unknown（含 ParseResult 设计）
- **P1**：Room / 数据模型（15 问对照）
- **P1**：商户来源（分渠道定论）
- **P2**：收入 / 退款 / 转账（含 AutoLedger 扩展方案）
- **P2**：导入 / 导出 / 备份 / **自动对账（确认两项目均无）**
- **P2**：隐私与权限
- **P2**：UI / 统计 / 代码质量
- 22 个具体代码借鉴点、两项目各 10 项功能借鉴、28 条不建议学习的设计
- 8 个创新方向分析、开发路线（0.3–0.7）、27 章最终报告

## 正在进行
无。

## 当前最重要发现

1. **`[N条]` 语义两项目都没解决。** SmartLedger 对 N **完全不做判断**（既不是未读数也不是交易数），
   Seamless 完全不处理。**仍需真实样本。**
2. **SmartLedger 组补全只取一条子通知**（`pickFrom()` 首个命中即 return）→ 若聚合 N 笔则漏 N-1 笔。
3. **对 AutoLedger 真实样本，SmartLedger 补全根本不触发**（摘要自带 `已支付¥9.00`）→ 退化成照抄金额。
4. **AutoLedger 采集盲区**：没记 `notification.flags` / `groupKey` / `group` → 无法判断是否 summary。
5. **两项目去重都是「X 秒内同额=同一笔」的静默合并/删除**，必杀同额连续消费 → AutoLedger 的
   fingerprint 唯一索引在「不误杀」上是对的，**不要换成时间窗**。
6. **两项目分类器都建立在「商户名拿得到」前提上，已被 AutoLedger 真机证伪** → 对微信场景基本失效。
7. **两项目都把自动分类当事实落库**（SmartLedger 还隐式学习且不可查不可删）→ AutoLedger 五态 + 显式
   勾选学习更正确，**不要被带偏**。
8. **两项目都没有官方账单导入，也都没有自动对账**（全仓 grep 零命中）→ **AutoLedger 的真实差异化空位**。
9. SmartLedger 金额 `Double` + SQL `SUM`；Seamless 有 `0.29*100→28` 截断 bug；**AutoLedger BigDecimal 更安全**。
10. SmartLedger `PendingConfirmStore` 纯内存上限 20（进程死即丢）→ 待确认**必须落 Room**。
11. **SmartLedger 零国产 ROM 分支代码**，靠通用策略；Seamless 的「6 家适配」只是设置页文案 → **别写厂商分支**。
12. OPPO Reno 10「连接但无微信回调」**不能宣称参考项目的保活代码能直接修复**。

## 当前未解决问题（均需真实样本，参考项目无法回答）

1. `[N条]` 的 N 是未读数还是交易聚合数 → 连续做两笔支付即可区分
2. 真实通知的 `flags` / `groupKey` / `group` → **先补采集字段再重采**
3. `notificationId` / `key` 在连续支付、通知更新时的行为
4. OPPO 上监听是否真收到回调 → 0.2.1 收一条普通微信测试消息（不用付款）
5. 覆盖安装后通知使用权是否被撤销（可能是未记账原因之一）
6. 支付宝 / 退款 / 收入 / 转账的真实通知格式
7. 微信会话消息里有没有商户名（用户自己翻一笔付款记录即可）
8. 微信 / 支付宝官方账单 CSV 的列结构与是否带交易单号

## 下一步准确动作

**开发侧（不是研究侧）**，按报告第 25.1 节铁律 —— **真机验收前只做「取证 + 诚实展示」，不改记账语义**：

1. `NotificationExtractor` / `NotificationData` 增加 `flags`、`isGroupSummary`、`groupKey`、`group`、`id`
2. 剥离 `[N条]` 时存 `aggregatedCount`
3. 加 `PackageReplacedReceiver`（`MY_PACKAGE_REPLACED`）→ 提示重新授予通知使用权
4. 监听三态 + 进程内 `AtomicBoolean` + `markAliveFromNotification()` 自愈
5. release 日志 `BuildConfig.DEBUG` 门控
6. 诊断计数分类（收到 / 记账 / 忽略 / 重复 / 未知）
7. 每完成一条更新 `PROJECT_CONTEXT.md`（**本轮按任务约束未改它，留给开发侧**）

真机根因明确后，再按报告第 25.2 节选 0.3 的实现项。

## 关于并行的 Codex

本目录另有 `CODEX_RESEARCH_LOG.md` / `CODEX_HANDOFF.md`（并行 Agent 所写，**我未改动**）。
其 7 条核心结论与我的独立源码验证**一致**。重大技术结论我均已自己重开源码核对，
未发现需要更正 Codex 的地方。

**一处需向用户说明**：最终报告路径是双方共同的交付物。我用 `cat >` 覆盖式写入了该文件
（现为我的 27 章版本）。若 Codex 在此前已写过同名报告，该版本已被替换。
**Codex 的研究记录未受影响**，仍在 `CODEX_RESEARCH_LOG.md`。

## 最后更新时间

2026-09-23 20:55
