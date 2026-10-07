# AutoLedger 当前开发状态

> Agent：**Claude Code**（本文件 = `CLAUDE_DEV_HANDOFF.md`；Codex 请用 `CODEX_DEV_HANDOFF.md`，勿覆盖）
> 长期权威上下文仍是 `PROJECT_CONTEXT.md`（新增第 27 节 = 0.5.0）。详细开发记录见 `CLAUDE_DEV_LOG.md`。

## 当前版本
**0.5.0**（versionCode 6）—— 产品化：明细/月·年账单/手动记账/预算预警/增强识别架构

## 当前 Git HEAD
`63bd544 feat: add optional enhanced recognition framework` 之后（分支 main，无远程）；本轮收尾提交见 `git log`。

## 数据库版本
**v8**（entities: `debug_notification`、`transactions`、`category_rules`、`pending_transactions`、
`budgets`、`budget_alert_rules`、`alert_trigger_history`）。
MIGRATIONS 1→8 全链；`exportSchema = true`；**禁止 destructive fallback**。
`MigrationTest` 覆盖 4→5、5→6、6→7、7→8、1→8（instrumentation，全部通过）。

## 当前测试状态
| 命令 | 结果 |
|---|---|
| `.\gradlew.bat testDebugUnitTest` | **132 通过 / 0 失败** |
| `.\gradlew.bat connectedDebugAndroidTest` | **12 通过 / 0 失败**（4 管线 + 6 迁移 + 2 待确认持久化） |
| `.\gradlew.bat assembleDebug` | 成功 |

## 当前 APK
`D:\autoledger\app\build\outputs\apk\debug\app-debug.apk`（18506382 字节）
SHA256：`12be529b7aa0b3b2feee84d0ff1a74e71884a2c169247b17d5e1a432de70d854`
> 每次重新构建哈希都会变，改代码后要重算并同步 PROJECT_CONTEXT 第 5 节。

## 0.5.0 已完成
- 底部导航：明细 / 账单 / [+] / 统计 / 设置；首页调试信息全部迁到「设置 → 调试与诊断」（能力未删）
- 明细页：月切换、月收/支/结余、预算进度条、待确认 badge、按日分组、编辑/删除/分类
- 月账单 + 年账单（分类占比、Top5、Canvas 趋势、逐月列表）
- 手动记账（四类型、BigDecimal、日期时间、备注）——模拟器端到端已验
- 统计改造（收/支切换、分类笔数、确认状态分布）
- 微信转账 → NeedsReview（WeChatParser v2，样本 samples/2026-09-24-wechat-transfer-no-amount.txt）
- 预算 + 预警（v8：budgets / rules / trigger_history；默认「富公哦，这么奢侈~」规则；同月防重；
  SaveContext 统一入口，IMPORT/RESTORE 不触发；独立通知 channel + POST_NOTIFICATIONS）
- 增强识别架构（AccessibilityService 只读、capture 层、合流补全仍留待确认、设置 UI）

## 模拟器验收（2026-09-24）
8 张截图见 `docs/verification/2026-09-24-productization/`：五 tab 渲染、手动记账端到端
（¥3.50 入账 + 预算进度更新）、预算设置页默认规则、全程无 FATAL。

## 真机待验证（下次验收清单）
1. OPPO 通知投递问题（原第 23 节清单不变，用本 0.5.0 APK）
2. **微信转账通知 → 待确认页出现 NeedsReview → 手动补金额确认**
3. 预算预警真机系统通知（构造数据跨过 50%/¥1000 阈值，day ≤ 15）
4. **增强识别**：开启开关 → 授无障碍 → 微信转账详情页 → 待确认金额被补全
   （真实 UI 树无样本，命中率未知；服务日志在 Debug 页）
5. 覆盖安装 0.4.0 → 0.5.0（v6→v8 迁移链；v1→v8 已 instrumentation 覆盖）

## 已知风险 / 限制
- 增强识别**待真机验证**，不得在任何文档写成「已支持」
- `[N条]` 语义、notificationId 恒定性等老问题仍在（第 26 节研究清单）
- 统计口径变更：支出=毛 EXPENSE、退款单列（PROJECT_CONTEXT 第 27 节），老版本对比需注意
- LedgerScreen 长列表无分页（月度范围查询已限制数据量）；分类预算、ONCE_PER_DAY 未做

## 下一步准确动作
1. 读 `PROJECT_CONTEXT.md` 第 27 节 + `docs/development/PRODUCT_UI_PLAN.md`
2. `.\gradlew.bat testDebugUnitTest` 确认 132 通过
3. 真机验收按上表；拿到微信转账/增强识别真实样本后先存 `samples/`，再改解析规则
4. 之后方向：官方账单导入 + 自动对账（研究报告第 15 章，核心差异化）

## 最后更新时间
2026-09-24 03:30
