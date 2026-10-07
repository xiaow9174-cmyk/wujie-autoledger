# 当前研究状态

> Agent：Codex / WebCodex 接力
> 只允许写 `D:\autoledger\docs\research\`，不得修改 AutoLedger 源码。

## 已完成
- LICENSE / README / Manifest / 权限与隐私核查。
- SmartLedger 与 Seamless 的通知监听、Parser、微信 `[N条]`、聚合通知、去重、待确认。
- 后台存活 / 保活、分类学习、Room / 数据模型、商户来源、收入/退款/转账边界。
- CSV / 导入导出 / 备份 / 自动对账能力核查。
- 统计、预算、搜索、手动记账与 AutoLedger 现状交叉比较。
- 已完成三项目功能矩阵、20 个具体借鉴点、两项目各 10 项功能借鉴、创新分析和版本路线。
- 最终报告已完成：`D:\autoledger\docs\research\SmartLedger与Seamless参考研究.md`。
- 详细证据仍保留在 `CODEX_RESEARCH_LOG.md` 与 `CLAUDE_RESEARCH_LOG.md`。

## 正在进行
无。研究任务已完成。

## 未完成
研究报告层面无未完成项。

## 当前最重要发现
1. SmartLedger 的 `[N条]` 逻辑不能回答 N 的真实语义；AutoLedger 仍需真实 `flags/group/groupKey` 样本。
2. 两参考项目的时间窗口去重都有误杀风险，不能替代 AutoLedger 严格 fingerprint。
3. SmartLedger PendingConfirm 只在内存；AutoLedger 若实现待确认应持久化。
4. SmartLedger 使用 Double；Seamless 的输入链仍经过 Double；AutoLedger BigDecimal 应保留。
5. AutoLedger 的“推测 ≠ 已确认”、显式 migration、严格 fingerprint、0.2.1 诊断分层是应保留的核心优势。
6. 两参考项目都没有成熟的微信/支付宝官方账单自动对账，这是 AutoLedger 的高价值创新方向。
7. OPPO Reno 10 当前 “listener 连接但没有微信通知回调” 仍未解决，不能宣称 SmartLedger/Seamless 的保活代码能直接修复。

## 当前未解决问题
1. 微信真实通知的 `[N条]` 语义、`flags/group/groupKey`。
2. notificationId / notificationKey 在连续支付、通知更新时的真实行为。
3. OPPO Reno 10 为什么只有连接事件、没有微信回调。
4. 支付宝、退款、收入、转账等真实通知格式。
5. 不同 ROM / 锁屏 / 长期后台下的真实行为。

## 下一步准确动作
研究无需继续。开发侧下一步应回到当前 0.2.1 真机诊断：
1. 先解决 OPPO 普通微信通知是否进入 `onNotificationPosted` 的问题。
2. 再采集真实支付通知的 `flags/group/groupKey`。
3. 真机根因明确后，再按最终报告第 25 节路线选择 0.3 的实现项。
4. ~~任何借鉴代码默认按【A】独立实现；如果以后直接复用 MIT 代码，再建立第三方版权/License 记录~~ —— **2026-09-28 已废止**：现行开源复用政策见 `PROJECT_CONTEXT.md` 第 1 节（功能优先 + 许可证合规；已核实 MIT 的项目允许参考/移植/改写，须保留原版权与 License 记录并经真实样本验证；原【C】级清单不受影响）。

## 最后更新时间
2026-09-23 19:05
