# AutoLedger UI 重构开发日志（Codex）

## 2026-09-24｜第一阶段：Design System → BottomNavigation → 公共组件 → 明细首页

### 修改文件

- `app/src/main/java/com/autoledger/ui/theme/{Color,Theme,Type}.kt`：建立参考图浅色调色板和字号层级。
- `app/src/main/java/com/autoledger/ui/navigation/AutoLedgerNavHost.kt`：自绘五栏底导航、线框图标和抬高的绿色加号；原有路由与跳转保留。
- `app/src/main/java/com/autoledger/ui/common/{Components,DesignComponents}.kt`：渐变月概览、圆角描边卡片、仅用于显示的千分位金额格式。
- `app/src/main/java/com/autoledger/ui/ledger/LedgerScreen.kt`：月份头、预算卡、权限提示、筛选胶囊、日期分组与交易行重排；展开、分类确认、编辑和删除入口保留。

ViewModel、Repository、Room、自动记账、通知监听、增强识别、预警规则、分类及统计计算未修改。新增“仅支出”只在当前列表做显示筛选；“全部”仍显示整月笔数。

### 编译、运行与视觉校准

基准：`D:\autoledger ui reference\AutoLedger UI 重设计｜6个核心页面\01 明细首页.png`（432×960）。运行：Pixel 6 AVD `autoledger_test`（1080×2400），截图缩小到 432×960。比较用六笔**仅在模拟器数据库中**的样例，支出 ¥1,276.40、收入 ¥3,500.00、结余 ¥2,223.60；样例没有加入应用代码。

| 阶段 | 截图 | 实际调整 |
|---|---|---|
| 初稿 | `docs/verification/ledger-round0-432.png` | 顶部约低 20 px、底栏起点约低 27 px、白卡缺乏层次 |
| 校准 1 | `docs/verification/ledger-round1-432.png` | 顶部留白与栏目间距、底栏高度、底色、总览高度；月份/概览/筛选/底栏基本对齐 |
| 校准 2 | `docs/verification/ledger-round2-432.png` | 修复公共卡片背景与描边、细化导航图标及加号、收紧日期和账单卡间距 |
| 最终微调 | `docs/verification/ledger-final-432.png` | 交易行增高至 67dp；主账单卡在缩放图中约 y538–751，参考稿约 y538–752 |

最终 `assembleDebug --offline --console=plain` 成功；APK 安装、冷启动、明细行点击、底栏切换后进程存活，最近 200 行 AndroidRuntime:E 无输出。APK：`D:\autoledger\app\build\outputs\apk\debug\app-debug.apk`，18,506,382 字节，SHA256 `6a806096e0032eab5238dc0912cf9d7077f57dcf16434573d3aad32a91e3b890`。

### 尚有差异与下一步

- 参考稿是静态示例：日期下的三笔顺序与真实交易时间倒序不一致；应用继续使用原有时间排序。模拟器中另外三笔样例还会出现在屏幕下方。
- 系统状态栏时间、图标及系统手势条由 Android 模拟器提供，与静态稿不同；未为了截图篡改系统栏行为。
- 参考稿顶部使用绿色“自动记账”胶囊且同时出现待授权提示；当前设备未授权时显示“待开启”，避免误称已启用。
- 后续按既定顺序进入 `AddTransactionScreen → ReportScreen → StatsScreen → SettingsScreen → BudgetScreen`，每页单独编译、截图、对比并更新日志。其他五页尚未做视觉校准。

## 2026-09-24｜第二阶段 1/5：记一笔

### 修改文件与实现

- `app/src/main/java/com/autoledger/ui/manual/AddTransactionScreen.kt`：自绘四类型切换、金额主输入卡、柔和圆形分类图标网格、日期/时间卡片、商户/备注输入卡和底部固定保存按钮。金额解析、日期时间选择、保存验证及成功返回仍调用既有 `AddTransactionViewModel`。

### 编译与静态检查

- `assembleDebug --offline --console=plain` 成功（完整五页当前代码均参与同一次构建）。
- 逐项检查了 Compose 层级、交互回调及引用的第一阶段颜色/卡片 Tokens；未运行模拟器，也未生成页面截图。
- 本机无 Android Emulator；参考图位于 `D:\autoledger\docs\ui-reference\03 记一笔.png`。后续需在可用模拟器运行后做截图与真实尺寸校准。

### 未解决差异 / Git

- 真实运行截图、字号/坐标/行高对照和 Pixel 级微调待设备恢复后执行。
- Git Commit：`UI: recreate add transaction screen`。

## 2026-09-24｜第二阶段 2/5：账单

### 修改文件与实现

- `app/src/main/java/com/autoledger/ui/report/ReportScreen.kt`：重排月份切换与月/年分段栏；月度分类统计和支出排行改为层级卡片，补充分类色彩图标、金额进度条与名次；“查看全部/收起”使用局部 UI 状态展开分类。年账单逐月进入月账单、汇总和全部报表数据继续使用原 ReportViewModel 输出。

### 编译与静态检查

- `assembleDebug --offline --console=plain` 成功，五页源码均参与编译。
- 静态核对 `D:\autoledger\docs\ui-reference\02 月账单.png` 的分段、摘要、分类统计与排行榜层级；保留原有月份/年份导航和数据映射。
- 本机无 Android Emulator，本页未安装、运行或截图；真实设备的坐标、字号与像素校准待后续完成。

### 未解决差异 / Git

- 当前还没有可用运行截图验证状态栏、滚动首屏实际高度和动态分类数据下的卡片长度。
- Git Commit：`UI: recreate report screen`（提交后记录）。

## 2026-09-24｜第二阶段 3/5：统计

### 修改文件与实现

- `app/src/main/java/com/autoledger/ui/stats/StatsScreen.kt`：新增标题与月份导航、支出/收入切换、本月金额卡、Compose Canvas 环形图、图例及分类排行卡片；排行和图例继续显示 StatsViewModel 的 summary、slices、daily 数据，环图弧长仅根据既有分类金额切片绘制。原分类确认状态与每日趋势入口保留。

### 编译与静态检查

- `assembleDebug --offline --console=plain` 成功（本页最新 UI 调整包含在内）。
- 静态核对 `D:\autoledger\docs\ui-reference\04 统计.png` 的月份、切换、金额、图表、图例和排行层次。
- 本机无 Android Emulator，本页未安装、运行或截图；真实设备截图校准待后续完成。

### 未解决差异 / Git

- 环图大小、动态类别颜色顺序及图表/排行首屏比例需用设备截图校准；系统栏也尚无真实画面验证。
- Git Commit：`UI: recreate stats screen`（编译后提交记录）。

## 2026-09-24｜第二阶段 4/5：设置

### 修改文件与实现

- `app/src/main/java/com/autoledger/ui/settings/SettingsScreen.kt`：重排标题与 AutoLedger 标识；使用统一分组卡片承载自动记账、通知访问状态、微信监听、分类规则、增强识别/无障碍权限、预算入口、数据清理、调试诊断和隐私信息，并自定义 Switch 色彩。各入口和开关继续连到原有回调与 SettingsViewModel。

### 编译与静态检查

- 本页源码 `assembleDebug --offline --console=plain` 成功。
- 静态核对 `D:\autoledger\docs\ui-reference\05 设置.png` 页面分组与图标标识，并逐项确认现有功能入口仍保留。
- 本机无 Android Emulator，本页未安装、运行或截图；真实设备截图校准待后续完成。

### 未解决差异 / Git

- 无实际设备画面验证首屏卡片位置、长页面滚动距离、Switch 的系统渲染尺寸和状态栏协调；需后续真实截图校准。
- Git Commit：`UI: recreate settings screen`（编译后提交记录）。

## 2026-09-24｜第二阶段 5/5：预算与预警

### 修改文件与实现

- `app/src/main/java/com/autoledger/ui/budget/BudgetScreen.kt`：本月预算、默认预算和预警规则统一为共享圆角卡片；调整预算金额层级、通知权限提示、新增规则入口、规则开关和规则操作区。当前/默认预算、阈值类型、比例或绝对值、日期上限、提醒文案、编辑/删除均继续使用既有 BudgetViewModel、BudgetRepository 数据和保存/删除流程。

### 编译与静态检查

- 本页源码 `assembleDebug --offline --console=plain` 成功。
- 静态核对 `D:\autoledger\docs\ui-reference\06 预算与预警.png` 的预算卡、规则卡和新增入口；保留 Android 通知权限请求与规则条件原值。
- 本机无 Android Emulator，本页未安装、运行或截图；真实设备截图校准待后续完成。

### 未解决差异 / Git

- 实际预算及规则数据会决定页面长度；尚未通过截图校准卡片高度、控件比例和长文案换行。
- Git Commit：`UI: recreate budget screen`（编译后提交记录）。


## 2026-09-25｜最后一轮视觉校准（六页统一微调）

### 修改文件与实现

- `ui/theme/Type.kt`：重排字号层级。新增 `headlineMedium`（30sp Bold）承接金额大字，`headlineSmall` 25sp 用作页面标题，`titleLarge` 19sp Bold 用作月份与卡片主数，其余档位同步收紧行高，金额一律 Bold，避免与正文同字重。
- `ui/navigation/AutoLedgerNavHost.kt`：底部栏改用 `windowInsetsPadding(navigationBars)`，行高 84→76dp 并去掉负 offset。此前「记一笔」被手势导航条压住，是因为底栏没吃系统 inset；现在圆角改回正圆，四个导航项图标与文字同一基线，选中态仍为绿色加粗。
- `ui/common/DesignComponents.kt`：新增共用 `SegmentedControl`（浅灰轨道 + 白色浮起选中块）、`LedgerSwitch`（设置与预算页共用一套绿）、`CategoryBadge`/`categoryGlyph`/`categoryTint`（分类首字 + 淡色底）。
- `ui/common/Components.kt`：`MonthSummaryCard` 高度 106→96dp、内距收紧；`SectionCard` 圆角统一 20dp；`StatusChip` 改 labelMedium + 更小内距；`ScreenHeader` 返回键改白色圆角方块 + 左尖角，标题升到 `headlineSmall`。
- `ui/ledger/LedgerScreen.kt`：顶部内距 14→8、项间距 16→13；月份行 38→34、箭头 30→28；预算卡 118→108、提示卡 54→50、交易行 67→62；分类徽标改用公共 `CategoryBadge`。
- `ui/report/ReportScreen.kt`：分段控件换公共组件；顶部内距与行距收紧；分类统计行的圆形 Material 图标换分类徽标，进度条配色改由分类取色。
- `ui/stats/StatsScreen.kt`：分段控件换公共组件；金额改 `headlineMedium` 并把笔数并进同一行；环形图与图例改为左右并排；分类排行并入单张卡片并加分隔线；**修复图标与分类错位**——原实现按排名 `statIcon(rank-1)` 取图标，导致「住房」显示餐具图标，现统一按分类取字形与颜色；小节标题统一 `titleSmall`。
- `ui/manual/AddTransactionScreen.kt`：分段控件换公共组件；金额卡内距收紧，`¥` 与数字同为 Bold 并按底部对齐；分类格从圆形 Material 图标改为参考图的圆角方块字形（选中态实心绿底白字）；保存按钮从固定底栏移入滚动区，位于字段之后、底栏之前，文案随交易类型变化。
- `ui/settings/SettingsScreen.kt`：顶部改为「设置 + AutoLedger 胶囊」（去掉副标题与方形头像）；分组间距 13→12；开关改用公共 `LedgerSwitch`；卡片圆角与其余页面统一 20dp。
- `ui/budget/BudgetScreen.kt`：`新增规则` 移到标题栏右侧胶囊，`预警规则` 行右侧改为「每条规则每月仅提醒一次」；本月预算金额升到 `headlineMedium`；规则开关改用公共 `LedgerSwitch`；间距与圆角随公共组件统一。

ViewModel、Repository、Room、自动记账、通知监听、微信识别、预算预警、分类逻辑与统计计算均未改动。

### 编译、运行与视觉校准

- `assembleDebug` 成功，APK：`app/build/outputs/apk/debug/app-debug.apk`。
- Pixel 6 AVD `autoledger_test`（1080×2400）安装并逐页截图，缩到 432×960 存档：`docs/verification/2026-09-25/{ledger,report,add,stats,settings,budget}.png`。
- 六页均完成真机走查：底栏不再遮挡「记一笔」；账单/统计/明细顶部留白与参考图对齐；分段控件三处一致；分类徽标在明细、账单、统计、记一笔四页同形同色；导航与 ViewModel 绑定正常。

### 未解决差异 / Git

- 预算页「本月预算」卡缺少参考图里的进度条与已用/剩余：该数据需要 `BudgetViewModel` 新增当月支出流，属业务层改动，本轮禁止修改，留待后续。
- 统计页参考图的「预算内」标签同理缺少数据源，未新增。
- 参考图设置页把分组标题放在卡片外并带字母图标徽标；本轮按要求只做间距/字体/开关/圆角统一，未重排结构。
- Git Commit：`ui: final visual polish`（提交后记录）。

## 2026-09-25｜自动记账核心能力审计与增强

### 审计结论（改之前的实际状态）

- **支付宝：完全不支持。** `ParserRegistry.default()` 只有 `WeChatParser`，`WeChatNotificationListenerService.SUPPORTED_PACKAGES` 也是硬编码的 `setOf("com.tencent.mm")`。
- **银行卡：完全不支持**，同上。
- **自动分类只有两条信号**：①用户规则（金额+时段）②金额启发式（2–3 元→交通、中午 ≤100→餐饮）。**没有商户维度、没有关键词表、没有历史映射**——根因是 `WeChatParser` 的通知里没有商户名，`merchant` 恒为 null。
- **分类反馈学习只在勾选「用于以后」时触发**（`learn=true` 才 `learnRule`），而且学的是「金额+时段」这种弱键；用户在明细里直接改分类不会留下任何东西。这正是「第一次未分类→改成餐饮→下次仍未分类」的成因。
- **微信增强识别读不到金额的两个直接原因**：`AccessibilityNodeAdapter` **只读 `node.text`，不读 `contentDescription`**（微信不少金额挂在自定义控件的 contentDescription 上）；`WeChatTransferExtractor` 的正则只认 `¥` + 两位小数，不认 `￥`、`元`、千分位、整数，且取第一个匹配、没有任何评分与排除规则，也没有失败诊断。

### 新增与修改

- `util/MoneyParser.kt`（新）：`¥` / `￥` / `元` / 千分位 / 整数金额解析 + 上下文评分 + 排除规则（时间、日期、手机号、尾号、单号、余额）+ 歧义判定。分不出高下返回 `Scan.Ambiguous`，**不返回分数最高的那个**。
- `classify/KeywordCategoryTable.kt`（新）：关键词 → 分类表，最长匹配优先，不设兜底分类。`classify/MerchantNormalizer.kt`（新）：商户键归一化（去空白/括号/点号、转小写，保留中文原字）。
- `data/local/MerchantCategoryEntity.kt`（新）：`merchant_category` 表 + DAO，唯一索引在 `merchantNormalized`。
- `classify/TransactionClassifier.kt`：改为四层——**用户规则 → 历史商户 → 关键词 → 金额启发式**。启发式**只在完全没有商户时启用**：有商户却判不出来就是「我不知道」，不许用金额盖过商户。全部落空 → 未分类。
- `data/repository/TransactionRepository.kt`：`setCategory` / `confirmCategory` / `confirmPending` 在有商户时**无条件**学习商户映射（金额+时段规则仍需显式勾选）；新私有 `suggest()` 把商户历史读成 Map 再交给分类器。
- `notification/AlipayParser.kt`（新）：三道闸——有交易动词、金额唯一且紧前面是完成态短语、方向唯一。任一不过 → `NeedsReview`（金额读得出就带上），没有交易动词 → `Ignore`。
- `notification/BankPaymentParser.kt`（新）：**不绑定任何银行**，按词形判断（消费/支出/扣款/入账/… + `人民币 X 元`）；银行差异只压在两个可编辑常量 `PREAMBLE`（包名白名单）和 `EXTRA_COMPLETION` 里。要求出现账户标识或人民币，否则当推广推送 `Ignore`。
- `notification/PaymentVerbs.kt`、`notification/TransactionPatterns.kt`（新）：收支方向信号与完成态短语两个解析器共用。`支付宝` / `收款方` 这类字段名先剥掉，否则「支付宝」三个字里的「支付」会让**每条**支付宝通知被判成支出。
- `notification/PaymentParser.kt`：新增 `packages`（监听白名单的唯一来源）与 `isEnabled(settings)`（各渠道开关由解析器自己认领）。`ParserRegistry.supportedPackages()` 派生白名单，`WeChatNotificationListenerService` 不再维护第二份列表。
- `settings/` + `ui/settings/`：新增支付宝、银行卡两个监听开关（沿用既有 `SwitchRow` 样式，未改任何视觉）。
- `capture/EnhancedCapture.kt`：`TextNode` 增加 `contentDescription` / `className` / `viewIdResourceName` / `boundsInScreen`（均有默认值），提取时 `text` 与 `contentDescription` 一并收集并改用 `MoneyParser` 评分；新增 `snapshot()` 供诊断。
- `accessibility/EnhancedCaptureService.kt`：读全树（含 contentDescription），提取失败且 `BuildConfig.DEBUG && debugModeEnabled` 时写入节点树转储；**Release 构建里这段代码不执行**。
- `diagnostics/DiagnosticEvent.kt`：新增 `ACCESSIBILITY_DUMP`。
- `ui/ledger/LedgerScreen.kt`：分类标签按来源区分「规则推测 / 历史商户推测 / 关键词推测」（纯显示映射）。

### 数据库

- **v8 → v9**，只新增 `merchant_category` 一张表，不动既有数据：老账的分类一条都不会被改写，学习只影响之后的交易。
- `app/schemas/.../9.json` 已导出。

### 编译与测试

- `assembleDebug` 成功；APK：`app/build/outputs/apk/debug/app-debug.apk`。
- **JVM 单测 188 个，0 失败**（新增 `MoneyParserTest`、`AlipayParserTest`、`BankPaymentParserTest`，并扩展分类器、增强识别、仓库与注册表用例）。覆盖需求里点名的 ¥3.50、￥88.00、1,299.00元、转账给某人、收到转账、银行卡消费、支付宝付款。
- **instrumentation 13 个，全部通过**（Pixel 6 AVD）：含新增 `migrate8To9CreatesMerchantCategoryTableWithoutTouchingHistory` 与改为 v1→v9 的完整迁移链路。
- 未改任何既有断言语义之外的行为；微信原解析器用例（含拒绝千分位、拒绝非两位小数、不默认支出方向）全部保持通过。

### 未解决差异

- **微信自动分类的天花板仍然是「通知里没有商户名」**。关键词与历史商户都以商户为键，微信通知不带商户就无从匹配——除非用户先补商户再定分类。这不是本轮能靠规则解决的，需要微信提供带商户的通知格式样本。
- 支付宝与银行卡**没有真机样本**，规则全部按「闸」而非「已验证句式」设计；`BankPaymentParser.PREAMBLE` 的包名未经真机核对，错的代价只是匹配不上。
- 增强识别端到端仍未真机验证；新增的 Debug 转储就是为拿到第一份微信交易页 UI 树样本准备的。
- Git Commit：`feat: layered auto-categorization, alipay and bank sources, wechat amount capture`（提交后记录）。

## 2026-09-25｜自动归类规则（Auto Category Rules）

### 功能定位

自动记账已经能认出交易，却常常判不出分类。本轮把「用户自定义规则」从
「勾选『用于以后同金额同时段』才会产生一条弱键规则」升级成**可视化、可增删改、可启停**的
显式规则，并把它放到分类链路的**最高优先级**。

最终优先级（`TransactionClassifier`）：

1. **自动归类规则**（本轮新增）——命中即采用，后续层一律不参与
2. 用户金额规则（金额 + 时段，原有）
3. 历史商户映射（原有）
4. 内置关键词表（原有）
5. 金额 + 时段启发式（原有，只在完全没有商户时启用）
6. 未分类

第 2 层是本轮之前就存在的「用户自定义规则」。**没有删、没有降级、没有改动**——
本轮要求的四层里没有它，但要求「不破坏已有功能」，所以保留原位，让新的显式规则排在它前面。

### 数据结构（Room v9 → v10）

新增表 `auto_category_rules`，`AutoCategoryRuleEntity`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | Long PK | 自增 |
| `name` | TEXT NOT NULL | 规则名；用户留空时保存前自动生成（`关键词 → 分类`） |
| `matchField` | TEXT | `SOURCE` / `MERCHANT` / `TEXT` |
| `matchType` | TEXT | `EXACT` / `STARTS_WITH` / `CONTAINS` |
| `matchValue` | TEXT | 关键词，保存前 trim，匹配时两侧再归一化 |
| `transactionDirection` | TEXT | `ANY` / `EXPENSE` / `INCOME` |
| `targetCategoryId` | TEXT | **项目已有的 `Category` 枚举名**（`FOOD`…），列名按需求用 `targetCategoryId`，值不是另一套 id |
| `enabled` | INTEGER | 停用只保留记录，不参与匹配 |
| `priority` | INTEGER | 新规则默认 100；第一版无调序 UI，字段与排序已就位 |
| `createdAt` / `updatedAt` | INTEGER | |

**多条件扩展点**：匹配器把一条规则拆成「方向 + 主条件」两个谓词，用 `List<(Subject) -> Boolean>.all()` 求值；
将来加 `来源包含 X AND 金额 < 100` 只是多推一个条件到这个列表。要支持任意数量条件，
则加一张子表 + 一次迁移，`auto_category_rules` 与求值循环都不用改。

`MIGRATION_9_10` **只 CREATE TABLE**，不 drop、不重建、不改已有列——账单、分类规则、
商户映射、预算三表一条不动。`schemas/.../10.json` 已导出。

### 匹配逻辑（`AutoCategoryRuleMatcher` + `MatchTextNormalizer`）

- 输入是 `Subject(source, merchant, text, direction)` 这个**交易切面**，不接 `TransactionEntity`——
  「规则能看到什么」在类型上就是明确的。
- **归一化两侧共用**：全角 ASCII → 半角、**去掉全部空白**、英文转小写；中文原样保留。
  所以 `  暨南大学  ` / `暨南   大学` / `暨南大学` 是同一个键，而 `瑞幸咖啡` 与 `瑞幸咖啡（望京店）` 不是。
- **排序 = 先试谁**：`priority DESC` → `EXACT > STARTS_WITH > CONTAINS` → `matchValue 更长` → `createdAt ASC`。
  第一、二条来自需求的冲突规则；后两条保证同一批规则每次给出同一个答案。
- 停用的规则在排序前就被过滤，**连比较都不参与**。
- `EXPENSE` 方向规则只接支出：退款、转账、方向未知都命不中，否则「只对支出生效」是空话。

### 接入自动分类

`TransactionRepository.save()` / `confirmPending()` 传入 `Subject`（来源 = `sourcePackage`、
商户 = merchant、文本 = 通知原文、方向 = 交易类型）。

新增 `lowerLayers` 开关：**收入 / 退款 / 转账只跑自动归类这一层**——金额启发式与金额规则都是
从支出场景总结出来的，套到收入上是瞎猜；但用户写的「收入 + 来源 X → 工资」必须命中，
否则方向字段就是摆设。这条分支有独立测试。

命中后 `categoryOrigin = "AUTO_RULE"`，明细页分类标签显示「自动归类」。
**仍是推测（`userConfirmed = false`）**，要用户确认过才算已确认——规则来自用户，
但具体这一笔是不是他说的那件事，仍然得看一眼。

### 入口与页面

- 设置 →「自动记账」卡片内，`管理分类规则` 按钮上方：**自动归类** / 「根据来源、商户或交易文本自动分配分类」+ 右箭头（新增 `SettingsLinkRow`，与 `SwitchRow` 同版式）。
- `Routes.AUTO_CATEGORY` → `AutoCategoryRulesScreen`（列表卡片：名称、`字段 · 方式 · 关键词`、`方向 → 分类`、启停 Switch、编辑 / 删除；右上角 `＋ 新增规则`）。
- `Routes.AUTO_CATEGORY_EDIT` → `AutoCategoryRuleEditorScreen`（新增与编辑共用，靠 `id` 区分；字段：名称、匹配字段、匹配方式、关键词、方向、目标分类 12 选、启停、保存）。预填走查询参数（`Uri.encode`），与列表路由共用同一个常量避免漂移。
- 删除确认文案：「删除自动归类规则？删除后不会修改历史账单，只影响之后的新自动记账。」
- 匹配字段下方加了一行说明：`来源 = 通知包名（如 com.icbc）；商户 = merchant；交易文本 = 通知原文。`
  **本项目的「来源」就是通知包名**，需求里「来源 包含 暨南大学」的例子在本项目里对应「交易文本」字段，
  不写清楚用户会拿商户名去填来源，规则永远命不中还查不出原因。

### 手动改分类 → 创建规则

`LedgerViewModel.setCategory` 先 `repository.find(id)` 读出**改之前**的那笔（改完就读不到旧状态了），
再调纯函数 `buildAutoRuleOffer(row, category)`。三条件同时成立才弹：
原本未分类 + 是自动记账（非 `manual`）+ 拿得出商户或来源。有商户用 `MERCHANT`，否则退回 `SOURCE`。

明细页弹 `AlertDialog`：标题「以后自动归类类似交易吗？」，正文「是否以后将{字段}「{值}」自动归类为「{分类}」？」，
按钮 **创建规则 / 仅这一次**。点「创建规则」只是带着预填跳进编辑页，**用户确认保存后才落库**；
两个按钮都会先 `dismissRuleOffer()`，同一笔不会反复弹。

判定抽成顶层纯函数 `buildAutoRuleOffer` 是因为它的触发条件很挑、且只在「刚改完分类」时出现一次，
真机上难以稳定复现——纯函数才能被单测锁住。

### UI 走查（Pixel 6 AVD）

设置页入口 → 列表页（表头、说明、空态）→ `＋ 新增规则` → 编辑页（全部字段与 12 个分类可选）
→ 填 `icbc` / 包含 / 支出 / 餐饮 → 保存 → 回到列表显示
`icbc → 餐饮`、`来源 · 包含 · icbc`、`支出 → 餐饮`、`启用`、`编辑/删除`，全链路走通。
`buildAutoRuleOffer` 触发的那条对话框**未在真机端到端验证**：`cmd notification post` 投递的是
shell 包名，被监听服务的来源白名单正确拦下，无法伪造 `com.tencent.mm` 通知——该路径由单测覆盖。

### 测试

- JVM **226 个，0 失败**（本轮前 188 → +38）：
  - `AutoCategoryRuleMatcherTest` 22 个（新）：三种匹配方式、字段不串味、方向/停用拦截、
    priority 与具体度/长度冲突、创建时间定序、归一化、`ordered` 排序。
  - `AutoRuleOfferTest` 7 个（新）：该弹/不该弹的边界与方向映射。
  - `TransactionClassifierTest` +3：自动归类胜过全部下层、`lowerLayers=false` 仍生效、无 `subject` 时退回下层。
  - `TransactionRepositoryTest` +6：规则接入 `save()` 的端到端（含收入路径与停用规则）。
- instrumentation **14 个，全部通过**（Pixel 6 AVD）：新增 `migrate9To10CreatesAutoCategoryRuleTableWithoutTouchingHistory`
  （老账单与商户映射原样保留、新表可写），完整迁移链路改为 **v1 → v10**。

### 兼容性

未改动：自动记账、微信 / 支付宝 / 银行卡解析、增强识别、预算预警、历史商户学习、
关键词分类、手动记账、账单编辑、既有金额规则与其 UI（`RulesScreen`）。
唯一被触碰的既有行为是「非支出交易原本完全不分类」→ 现在会先过自动归类规则，
不命中仍保持未分类（有测试锁住）。

### 后续扩展点

- **规则调序 UI**：`priority` 字段与排序规则已就位，加「上移/下移」只需重写数值，无需迁移。
- **多条件**：见上文数据结构一节。
- **来源字段语义**：如果将来要支持「来源 = 商户名/门店名」这类需求，需要解析层先产出该字段，
  不能靠改 `SOURCE` 的定义来凑。
- Git Commit：`feat: add automatic category rules`（提交后记录）。

## 2026-09-25｜品牌改名与启动图标

### App 显示名称 → 误解记账

只改**显示文字**，`applicationId` / `namespace` / `package` / 类名 / `Theme.AutoLedger` 样式名一律未动（`aapt dump badging` 确认 `package: name='com.autoledger'`、`versionCode='6'`、`versionName='0.5.0'` 全部不变）。

| 位置 | 改动 |
|---|---|
| `res/values/strings.xml` `app_name` | `AutoLedger` → `误解记账` |
| `res/values/strings.xml` `notification_listener_label` | `AutoLedger 通知监听` → `误解记账 通知监听` |
| `res/values/strings.xml` `enhanced_capture_service_label` | `AutoLedger 增强识别` → `误解记账 增强识别` |
| `SettingsScreen` 顶部品牌胶囊 | `AutoLedger` → `误解记账` |
| `SettingsScreen` 增强识别说明文案 | `AutoLedger 会读取微信…` → `误解记账 会读取微信…` |
| `SettingsScreen` 版本页脚 | `AutoLedger ${VERSION}` → `误解记账 ${VERSION}` |
| `DebugLogScreen` 剪贴板标签 | `AutoLedger 调试日志` → `误解记账 调试日志` |
| `DebugLogExport` 导出头 | `=== AutoLedger 通知调试日志 ===` → `=== 误解记账 通知调试日志 ===` |

`AndroidManifest.xml` 的 `android:label` 继续引用 `@string/app_name`，**没有硬编码品牌名**。

### 启动图标

源图：`D:\误解记账图标.png`（1254×1254 RGB，黄色底 `#FEE11A`，人物满幅 + 底部「误解记账」四字）。

**先量再切，不猜缩放比例。** 对源图取「与底色距离 > 90」的非黄像素，按区域测最远半径（圆心 = 627,627）：

- 头部（y<380）：`r = 641.9px`
- 底部文字带（y∈[920,1175], x∈[140,1120]）：`r = 721.0px` ← **临界**
- 全部内容：`r = 780.9px`

取临界 `critical = 721.0px`，让关键内容落在 **66dp 安全圆（半径 33dp）** 内：

```
side_dp = 1254 × 33 / 721.0 = 57.39dp
```

代入校验：关键内容 `33.00dp` ✓，全部内容 `35.74dp < 36dp`（72dp 圆形 mask 半径）✓ —— **圆形/圆角/Squircle 任意 mask 下头部与文字都不会被切**，连最靠外的衣角都在 mask 内。

底色取四边采样中位数 `#FEE11A`，与源图边缘实测色差 ≤3/255，合成后无接缝（沿中线扫描确认除我画的参考圆外无色阶跳变）。

生成资源（源图**未重绘、未裁改内容**，只做等比缩放 + 居中）：

| 资源 | mdpi | hdpi | xhdpi | xxhdpi | xxxhdpi |
|---|---|---|---|---|---|
| `mipmap-*/ic_launcher_foreground.png`（108dp 画布） | 108 | 162 | 216 | 324 | 432 |
| `mipmap-*/ic_launcher.png`（legacy 满铺方图） | 48 | 72 | 96 | 144 | 192 |
| `mipmap-*/ic_launcher_round.png`（黄底 + 缩放图，内容半径 0.44N < 0.5N） | 48 | 72 | 96 | 144 | 192 |

- `mipmap-anydpi-v26/ic_launcher.xml`：foreground 改指 `@mipmap/ic_launcher_foreground`（原 `@drawable/ic_launcher_foreground` 是深绿矢量，已删除），background 仍 `@color/ic_launcher_background`。
- **新增** `mipmap-anydpi-v26/ic_launcher_round.xml`：同套 adaptive，圆形交给系统 mask。
- `values/colors.xml` `ic_launcher_background`：`#1B5E20` → `#FEE11A`（源图实测底色）。
- `AndroidManifest.xml` 补 `android:roundIcon="@mipmap/ic_launcher_round"`；`android:icon` 保持 `@mipmap/ic_launcher`。

foreground 是**透明边距 + 居中图**，四周黄由 background 层铺满——这样适配图标在任何 mask 下外圈都是连续的黄色，不会露出方角。

### 验证

- `aapt dump badging`：`application-label:'误解记账'`；全部密度 `application-icon-*` 都解析到 `res/mipmap-anydpi-v26/ic_launcher.xml`；`ic_launcher_background = 0xfffee11a`；`mipmap/{ic_launcher, ic_launcher_round, ic_launcher_foreground}` 均已打包。
- **卸载旧包后全新安装**（清 Launcher 图标缓存），抽屉节点文本为 `误解记账`，截图取该单元格做像素统计：黄色系 19.6%、旧深绿 `#1B5E20` 占 0.0% → 换图标生效。
- 设置页节点文本确认顶部胶囊为 `误解记账`。
- `assembleDebug` 成功；**JVM 226 个 + instrumentation 14 个（Pixel 6 AVD）全部通过**。
- 未改 ViewModel / Repository / 数据库 / 通知监听 / 自动记账 / 分类 / 预算 / 统计 / 任一解析器。

### APK

`app/build/outputs/apk/debug/app-debug.apk`

- Git Commit：`chore: rename app and update launcher icon`（提交后记录）。

## 2026-09-26｜启动图标更新（极简笔记本）

### 图标源

`D:\误解记账图标.png`（1254×1254 RGB，奶油色圆角方块 + 绿色线圈笔记本 + 金色星光，设计终稿，未重绘、未加字、未改色）。

### 修改文件

- `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher_foreground.png`（108dp 画布）：源图等比缩放居中，四周透明，由 background 层铺底。
- 同目录 `ic_launcher.png`：legacy 满铺方图（48/72/96/144/192），直接取源图缩放。
- 同目录 `ic_launcher_round.png`：圆形版，底色 `#FDFCFD` 圆底 + 缩放源图，绿色主体半径 0.44N < 0.5N，圆形蒙版 4× 超采样抗锯齿。
- `values/colors.xml`：`ic_launcher_background` `#FEE11A` → `#FDFCFD`（源图四边 3% 边距中位数，与源图边缘实测色差 ≤3/255，接缝不可见）。
- `mipmap-anydpi-v26/ic_launcher.xml`、`ic_launcher_round.xml`：结构不变（`@color/ic_launcher_background` + `@mipmap/ic_launcher_foreground`）。
- `AndroidManifest.xml`：`android:icon` / `android:roundIcon` 原本即正确引用，未改动。
- 无残留旧资源：旧前景/背景文件均被原位替换，drawable 中无 `ic_launcher_*` 残留。

### Adaptive icon 安全区

源图实测：奶油方块（含阴影）占图幅 93.5%，绿色笔记本主体最大半径 = 图宽 47.5%（f=0.4753），星光 37.1%。

- foreground 图宽 = 33dp / f = **69.43dp**（108dp 画布的 64.3%），绿色主体最大半径恰为 **33dp**，落在 66dp 安全圆（半径 33dp）内；金色星光 33×(0.3711/0.4753)=25.7dp，同样安全。
- 72dp 圆形 mask 下绿色主体 ≤33dp < 36dp 半径，**圆形/圆角/Squircle 任意 mask 绿色主体与星光均不被裁切**；超出部分只有近白色方块边角与阴影，与背景色同为近白色，裁切不可见。
- 背景层纯色 `#FDFCFD` 铺满 mask，任何形状下外圈连续、无方角露出。

### 编译与验证

- `assembleDebug` 一次通过。APK：`app/build/outputs/apk/debug/app-debug.apk`，18,797,929 字节，SHA256 `2976f16dec9acfd788e6bc32b3dbcef7d94470637287f3abfd66f179f495d450`。
- `aapt dump badging`：全部密度 `application-icon-*` 均解析到 `res/mipmap-anydpi-v26/ic_launcher.xml`；资源表 `ic_launcher_background = #fffdfcfd`。
- Pixel 6 AVD 安装后打开应用抽屉：图标为白圈 + 奶油方块 + 绿色笔记本，逐像素扫描（白边 251–253 / 奶油 252,245,233 / 深绿）与源图一致，主体四周留白、**无裁切**，标签 `误解记账`。
- 主屏 dock 预测位曾显示本图标，外圈有一层薄荷色环；同一位置 Gmail 图标外为粉色环——该环是 launcher 对「Predicted app」预测位的装饰（抽屉与普通位均无），非本应用资源问题。
- 未改包名 / applicationId / namespace / 业务逻辑 / 数据库 / 通知监听 / 自动记账 / 分类 / 预算 / 统计。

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


## 2026-09-26 数据迁移 Phase 6（CSV 导入 + 微信/支付宝 Adapter）
已随 `0a1024c`、`44795bc` 提交。Generic CSV 导入闭环：`CsvImportEngine.read` 先按 UTF-8→GB18030 试解码（显式指定编码优先），`CsvColumnDetector.findHeader` 跳过导出说明页找真实表头，列别名归一后自动识别，用户确认映射与外部分类名，再经 `ImportPreview` 展示笔数/方向分布/无法识别/可能重复，确认后才由 `ImportRepository` 事务批量写入。金额用 `MoneyParser.parseImportAmount`（¥3.50 / ￥88.00 / 1,299.00元 / ±35.60），日期用 `ImportDateParser`（yyyy-MM-dd HH:mm:ss、yyyy/MM/dd、yyyy年MM月dd日 等，解析失败记问题行、**不填当前时间**）。重复检测 `ImportDuplicateDetector` 用外部单号指纹 + 时间/金额/方向/归一商户的内容指纹，跨批次也在同一集合内判重，默认跳过。

列别名修掉两处真实缺陷：①「商品」原同时命中商户与商品说明，微信商户列会被商品名占掉——现「商品 / 商品说明」统一进商品描述列（并作为自动分类关键字），商户只认「交易对方 / 商户 / 对方 / 商家」；②「商家订单号」不再抢占「交易订单号」。表头归一额外剥掉「(元)」「/元」单位，微信「金额/元」可直接识别。

微信/支付宝 Adapter 只产出 `CanonicalImportTransaction`，写库统一走 `ImportRepository`；只剔除明确的分隔线与「共 N 笔记录」尾注，其余认不出的行进「无法识别」不静默丢弃；状态列出现明确退款字样才判退款并给出警示。钱迹/一木/随手记/鲨鱼只建框架 + 通用 CSV 兜底，`canHandle` 恒 false，报告标注待真实样本验证。

## 2026-09-26 数据迁移 Phase 7（导入写库验证）
新增 `ImportRepositoryTest`（androidTest，**in-memory Room**，不碰用户库）11 例：整批事务写入与来源标识、`checkpoint` 失败整批回滚不留半截、预览判重不写库、跳过重复保留原有行、指纹不同但内容相同仍判重、选择保留重复时换新指纹避撞唯一索引、CSV 分类名映射为 USER 已确认、用户选「未分类」不被自动规则覆盖、无分类时回落自动归类规则 / 商户学习映射、进度回调。测试数据均为临时构造。

验证结果：JVM 262 个全绿；instrumentation 29 个全绿（原 18 + 新 11）；`assembleDebug` 通过，APK `app/build/outputs/apk/debug/app-debug.apk`（20,201,208 字节）。未改通知监听、自动分类优先级、预算计算与数据库结构（仍 Room v11）。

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


## 2026-09-26 分类学习 Phase 2-4：证据模型 + 用户反馈 + 分类器接入

### 改前的分类链路

`AutoCategoryRule` → 金额+时段规则 → **`merchant_category` 单值映射（1 次即生效）** → 关键词表 → 金额启发式。旧映射表每个商户只存**一个**分类，`touch()` 直接覆盖，`hitCount` 从不参与决策。后果：用户 5 次餐饮后改 1 次购物，历史只剩「购物 ×6」；没有方向维度，支出习惯会套到收入上；同一笔账反复编辑会不断 +1。

### 本轮结构

新增 `category_learning_events`：**一笔账最多一条证据**（`transactionId` 唯一索引 + `(merchantNormalized, direction)` 普通索引）。用户反复改同一笔账走 UPDATE，不会攒出多条「习惯」。`CategoryLearningSource` 区分 `USER_EDIT / USER_CONFIRM / USER_MANUAL / MIGRATED`。

`CategoryLearningPolicy` 集中四个阈值：证据总数 ≥3、主分类次数 ≥3、占比 ≥0.80、领先第二分类 ≥2。**只看占比不够**——`2/2=1.0` 只见过两次，`5餐饮/4交通=0.56` 用户自己都在摇摆，`4餐饮/2购物` 占比不达标。档位 `LEARNING / MEDIUM / CONFLICT / HIGH`，只有 HIGH 允许自动套用。

**只有用户能写证据表**：通知自动入账、导入账单都只读不写。自动结果回流成证据会让一次误判变成事实、下一轮更确信——这是本设计最重要的红线，有专门测试锁住。

### 迁移 v11→v12

纯新增表 + 数据搬运，既有表一条不动。旧 `merchant_category` 的 `hitCount` 搬成等量证据行，用**负的合成 transactionId**（真实账单自增从 1 起，永不冲突）。两个推定值写进迁移注释：方向一律 `EXPENSE`（旧表无方向列，收窄只会少匹配、不会把支出习惯套到收入上）；`hitCount` 视作独立证据条数（旧结构没留 transactionId，无从还原）。旧表原样保留，备份结构不变。

### 分类优先级（新）

`AUTO_RULE` → `RULE` → **`LEARNED`（高可信习惯）** → `KEYWORD` → `HEURISTIC`。学习排在关键词之前：用户长期把某商户归为数码，不该被内置词表的「购物」顶掉。旧的单值商户映射层已从决策链路移除（否则 1 次编辑仍会绕过阈值自动生效）。

### 其他

`MerchantNormalizer` 增加支付渠道处理：`支付宝-瑞幸咖啡` 剥成 `瑞幸咖啡`；整串就是渠道名（微信支付通知的标题就是「微信支付」）返回 null，否则所有微信支出会共用一个学习键。没有分隔符的写法（`微信支付给X`）不猜，宁可学不到。

学习开关 `categoryLearningEnabled` 默认开启；关闭后**既不记录也不套用**（只关写入却继续套用，用户会以为关掉了）。开关在进入数据库事务**之前**求值，避免在事务里挂起等待 DataStore 抢同一个执行器。

### 验证

JVM 322 个（0 失败，2 跳过）、instrumentation 37 个（0 失败）、`assembleDebug` 通过。覆盖：单次/两次不足而三次达标、冲突不自动、同一笔改十次只留一条证据、方向独立、删除账单同步删证据、关掉开关既不学也不用、自动结果不产生证据、导入 100 条分类不产生证据、规则胜过习惯、习惯胜过词表、渠道名不可学、迁移 11→12 与 1→12 全链路。

## 2026-09-26 分类学习 Phase 5-7：开关与管理页、备份集成、真机验收

### 设置与管理页

「自动记账」分区新增 `学习我的分类习惯` 开关（默认开启）与 `分类学习` 入口。管理页列出系统对每个交易对方的了解，用「高可信 / 学习中 / 存在冲突 / 继续学习中」四档人话表达，**不显示置信度小数**；点开单个商户可看到完整分布（餐饮 5 次、交通 4 次这种），并可「忘记这个交易对方」或「清除所有分类学习记录」。两个动作都只动 `category_learning_events`，账单、自动归类规则、预算一概不碰，确认框里也写明了这一点。明细页的分类胶囊新增 `LEARNED → 历史习惯` 标签，用户能一眼看出这个分类是他自己的习惯而不是系统猜的。

### 备份集成

`BackupSnapshot` 增加 `learning` 字段，完整备份多写一个 `category_learning.json`。**backupFormatVersion 保持 1**：当前版本读取没有该文件的旧备份时按空学习数据处理。旧 App 会严格校验文件清单，因此**不承诺旧 App 读取新版备份**；这里保证的是当前版本向后读取历史备份。恢复时学习证据的 `transactionId` 跟着账单 ID 重映射（否则会指到本机另一笔无关账单）；指向不存在账单的孤儿证据在写入前裁掉，而不是让整份备份校验失败——一条陈旧记录不该让用户完全无法备份。普通账单 CSV 导出**不含**学习数据。

### 真机验收（Pixel 6 AVD）

完整走通验收场景：连续 3 次手动把 `wangjingbistro` 记为餐饮 → 分类学习页显示「餐饮 · 3 次支出记录 · 高可信」→ 导入一笔文件里没有分类的同名账单 → 自动归为餐饮，数据库 `categoryOrigin=LEARNED`、`userConfirmed=0`，明细展开显示「餐饮 · 历史习惯」。同时确认：导入 1 笔后学习证据仍是 3 条（导入不产生学习）；「忘记这个交易对方」删掉 3 条证据后 4 笔账单原封不动。

### 验证

JVM 325 个（0 失败，2 跳过）、instrumentation 42 个（0 失败）、`assembleDebug` 通过。APK `app/build/outputs/apk/debug/app-debug.apk`（19,206,040 字节）。Room 11→12，未改通知监听、自动记账解析、预算与统计。

## 2026-09-27 开发者声明与开发者留言

### 设置页

在「隐私」之后、版本页脚之前新增最后一个正式设置项：**开发者声明 / 关于误解记账、数据与隐私**，点击进入 `DeveloperStatementScreen`。版本号是页脚不是设置项，所以它仍在最底部。未改动自动记账、分类学习、预算、数据备份、导入导出任何一项。

### 声明页

分四节（关于误解记账 / 关于你的数据 / 关于自动分类 / 其他说明），每节一张 `ReferenceCard`，小节标题沿用 `titleSmall` + 深绿，正文 `bodyMedium`，段间距 10dp，整页 `LazyColumn` 可滚动。不使用 Markdown 渲染器，正文是写死的 Compose `Text`。

正文末尾留出间距后是行内链接 **查看更多 →**。它**不是按钮**：蓝色 `#1A6FE0` 纯文本，颜色定义在 `Color.kt` 的 `LedgerLink`，只用于链接、不参与主题配色（改 Accent 会连带改掉整个 App 的观感）。触控区靠 `.clickable` 之后的 padding 撑到约 48dp，`role = Role.Button` 让 TalkBack 读成按钮。链接不带「彩蛋 / 秘密 / 隐藏」字样。

### 留言页

`DeveloperMessageScreen`，标题「写在最后」。只读、无输入、无 Room、无 DataStore、无网络。正文用 `bodyMedium` 并把行高放大到 1.5 倍——通篇没有小标题的连续长文，默认行距会糊成一片。`Column + verticalScroll`，不设 `maxLines`。

### 正文来源与编码（本轮重点）

`docs/developer-message.txt`（UTF-8、无 BOM、CRLF、6854 字节、2412 字符）**逐字节复制**到 `app/src/main/res/raw/developer_message.txt`。**未做任何转码、润色、改标点或调整段落**——两个文件 SHA256 相同（`0d8fe232…`），APK 内 `res/raw/developer_message.txt` 解出来也逐字节相同。

运行时显式 `bytes.toString(Charsets.UTF_8)`，不碰平台默认编码；顺带 `removePrefix("\uFEFF")` 兼容将来带 BOM 的源文件，并把 `\r\n` 归一成 `\n` 只用于显示（两者都是一个换行，而归一化能让 `\r` 不会在某些排版路径下渲染成方块）。**归一化只作用于展示文本，打包资源保持原样。**

正文不放进 `strings.xml`：里面有中文引号、破折号、`>_<` 等字符，塞进 XML 字符串要大量转义，且 `res/raw` 完全不经过 XML 处理，乱码与转义风险最低。App 运行时不访问开发机的 `D:\` 路径，正文随 APK 打包。

### 测试

JVM 新增 `DeveloperMessageTest` 5 例：打包资源与原始文件**逐字节相同**、解码只改变行尾（把 LF 还原成 CRLF 后与源文件字符串完全相等，任何丢字/吞段落都会红）、无 U+FFFD 与「锟斤拷」、空行与字符数一致、带 BOM 输入能被剥掉。断言刻意不写死正文片段——作者以后改字不该让测试变红，改错编码必须红。

instrumentation 新增 `DeveloperMessageResourceTest` 2 例：走真实资源系统读回正文，中文完好、首尾字符与原文一致、重复读取结果相同（证明重启后照样可读）。

真机（Pixel 6 AVD）走通：设置页底部「开发者声明」→ 声明页四节正文 → 滚到底蓝色「查看更多 →」（实测像素 `#1A6FE0`）→ 留言页全文（含中文引号、破折号、`>_<`、末尾署名行）无乱码 → 返回键逐级回到设置。

### 验证

JVM 330 个（0 失败，2 跳过）、instrumentation 44 个（0 失败）、`assembleDebug` 通过。APK `app/build/outputs/apk/debug/app-debug.apk`（19,428,136 字节，SHA256 `cebfe112…`）。无数据库变更，无需 migration。

## 2026-09-27 自定义分类（并行数据层，不改 Category 枚举）

### 架构

不推翻 `Category` 枚举，而是**并行新增一层**：内置分类继续走枚举（枚举名已写进历史账单、分类学习证据、自动归类规则和备份文件，换掉它意味着同时动这些地方，一次失误就是老账单分类集体读不出来），自定义分类存新表。账单加可空列 `customCategoryId`：null 走原逻辑，非 null 展示时优先——所以**老账单一个字节都不用改**。

选了自定义分类的账单，`category` 列填兜底的 `OTHER`，真分类由 id 决定。这样统计、备份、删除改绑都能沿用原来那列的语义。为此新增统一的 `CategoryOption`（`BuiltIn` / `Custom`），UI 与统计一律按它分组/展示，避免到处写 `if customCategoryId != null`。

### Room v11 → v13

`MIGRATION_12_13`：建 `custom_categories`（`name` 唯一索引、`sortOrder` 索引）+ `transactions` 加可空列 `customCategoryId` 及索引。**纯新增**，不 drop、不清库、不用 destructive fallback。schema 由 `exportSchema=true` 导出 `13.json`，`MigrationTestHelper` 逐列逐索引比对，并断言老账单的 `category` 枚举值原样读出、新列为 NULL。

### 删除：按「有没有账单在用」走两条路

`CustomCategoryRepository` 是唯一写入口。`usageCount` 为 0 → 二次确认直接删；不为 0 → 必须先选替换目标，`replaceAndDelete` 在**一个事务**里改绑全部账单再删分类，`checkpoint` 故障注入验证两侧一起回滚。改绑只动两列，不碰 `userConfirmed` / `categoryOrigin`——换绑分类不等于用户没确认过。**账单一条都不会少**，也不做外键 CASCADE（恢复备份要重映射 ID，级联与批量插入的顺序耦合太紧）。

删除对话框先查用量：查询期间不弹窗，避免读到上一次（别的分类的）计数。

### 分类学习的边界（§16 决策：选 B）

**自定义分类不产生学习证据。** 证据表存的是内置枚举，照常记录会把这一笔记成「其他」的习惯——拿一个根本不成立的结论去污染自动分类，比不学更糟。同理也不写金额规则、不提示建自动归类规则（目标分类只能是内置分类）。测试锁住这一点。

### 统计 / 展示 / 导出

`CategorySlice` 改持 `CategoryOption`；`StatsViewModel` 与 `ReportViewModel` 注入自分类仓库，**共用同一份快照**，避免分类刚改完的瞬间图与字对不上。分组索引先建 `id → 分类`，不逐笔扫表。明细页、账单页、账单长图、CSV 导出的分类列都走同一个还原入口——**CSV 导出自定义分类名，不导 `OTHER` 也不导 id**。

### 备份（格式版本不提升）

`BackupSnapshot` 新增可选成员 `customCategories`（默认空），多写一个 `custom_categories.json`。**`backupFormatVersion` 保持 1**：当前版本读取没有该文件的旧备份时按空分类处理；旧 App 严格校验文件清单，**不保证读取新版备份**。`databaseVersion` 可接受区间放宽到 `10..13`。恢复时先按名字（大小写不敏感）合并分类，再建 `oldId → newId` 映射改账单 ID——合并恢复时本机可能已经有同 id 的别的分类，照搬备份 ID 会让账单指到无关分类上。指向不存在分类的账单**只清那个 id，绝不丢账单**，且清理必须发生在 `validate` 之前，否则一条陈旧引用会卡死整份备份。

### 验证

JVM 351 个（0 失败，2 跳过）、instrumentation 59 个（0 失败）、`assembleDebug` 通过。APK `app/build/outputs/apk/debug/app-debug.apk`（19,428,136 字节，SHA256 `b443124d…727a3`）。

真机（Pixel 6 AVD，DB v13）走通：设置 → 分类管理（系统分类只读 12 项 + 我的分类）→ 新建 → 记一笔选择器里出现并选中 → 保存后账单 `category=OTHER, customCategoryId=1, origin=USER` 且**学习证据仍为 0** → 明细显示分类名而非「其他」→ 删除时提示「正在被 1 笔账单使用」→ 选餐饮改绑 → 分类删除、账单仍在并变成餐饮 → 改名后 id 不变、明细显示新名。

**未做真机验证**：备份/恢复往返（由 13 个 instrumentation 测试覆盖）、「明细里改分类」这一处入口（与记一笔共用同一套选项还原逻辑）。分类名的中文输入受 `adb shell input text` 限制无法在模拟器键入，改用 ASCII 名称验证流程；中文校验由单元测试覆盖。

## 2026-09-27 Final Audit

- 范围：导航/入口、通知解析与去重、分类优先级/学习/自定义分类、统计、预算、导入导出、备份恢复、Room 迁移、DataStore、开发者资源、隐私/权限、线程/大数据、错误与空状态、lint、全量测试和 AVD smoke。
- P1 修复：从内置分类改到自定义分类、或清空分类时，旧 learning evidence 未删除；新增两个 JVM 回归测试，证据删除与分类更新同在 `write` 事务。
- P1 修复：长图预览 `produceState` 导致 `lintDebug` error；改成 `remember + LaunchedEffect`，解码保持 `Dispatchers.IO`。
- P2 修复：补 `dataExtractionRules` 和 `fullBackupContent=false`，排除财务数据库、设置与文件的系统云备份/设备迁移。
- 未改：通知指纹只去除完全相同的重复投递；缺同一交易被 OEM 改写的真实样本。导入判重/范围导出/备份仍会加载相关全集；5 万行解析有测试，5 万笔完整设备压力未做。自定义分类仍不参与学习和自动规则。支付宝/银行通知及无障碍增强识别仍缺真机样本。
- 验证：JVM 353 / 0 失败 / 0 跳过（真实微信 XLSX、支付宝 CSV 参与）；instrumentation 57 / 0 失败 / 2 跳过，Room 1→13 全链通过；lint 0 error / 56 warning；assembleDebug 成功；AVD 全新启动与主导航/关键子页 smoke 未见崩溃。
- 产物：`app/build/outputs/apk/debug/app-debug.apk`，19,428,307 字节，SHA-256 `2C516BD1DBFF1FE487C49B30896A1FB770504EF4F4CE115A08111DEA82F6DDB5`。
- 完整报告：`docs/development/RELEASE_AUDIT_2026-09-27.md`。

## 2026-09-27 自动记账识别与分类链路专项升级

### 起点与事实来源

参考项目源码本轮已落到 `docs/reference-source/{SmartLedger-master,seamless-bookkeeping-main}`（**只读，已加入 .gitignore，不随本项目分发**）。GitHub 仍不可访问，所以**没有再联网抓取**，改用本地源码逐行复核既有研究文档 `docs/research/SmartLedger与Seamless参考研究.md`：**结论与研究文档一致，设计文档据此未推翻**。复核记录写在 `docs/development/AUTO_BOOKKEEPING_REDESIGN.md` §17。

复核中被源码证实的三条关键事实：
- Seamless 的**无障碍只覆盖转账/红包/支付宝转账**，且 `merchant = ""`——**它对普通微信支付的商户名毫无帮助**，本轮必须自己实现。
- SmartLedger 的聚合补全有作者写在注释里的理由（部分机型 `groupKey` 不一致），但 `pickFrom()` **只取第一条子通知**，且**会退化成「同包 5 分钟任意通知」**——后者会把别的交易的金额安到这笔上。
- 两家的去重（10/60/120s 与 ±60s）都会**静默吞掉同额连续消费**。

### 本轮六个阶段

1. **捕获完整性**（`23f0c11`）：补 `tickerText` 与 MessagingStyle；新增 `GroupedNotificationResolver`（只认同 `groupKey`、遍历全部子通知、无时间回退）与 `PaymentSignal`（复用既有完成态短语，噪声词让位于强信号）。
2. **金额解析**（`94dc3b4`）：微信金额支持千位逗号，**但只在严格三位分组时**。
3. **支付结果页提取**（`3a467c5`）：新增 `WeChatPaymentResultExtractor`，三道闸（完成态短语 / 唯一金额 / 非转账红包）+ 无唯一商户候选就不猜；**不写死任何 viewId**。
4. **关联层**（`24b2823`）：新增 `PaymentEventCorrelator` 与 `TransactionRepository.fillMerchant`。**选 B 方案**——通知先入账，无障碍事后补缺失的商户，失败模式是降级而不是丢账。
5. **去重**（`deb878f`）：锁住「摘要展开天然幂等」与「两笔同额消费必须各记一笔」；把「同一通知重投但 postTime 变」记为**已知限制**而不是悄悄合并。
6. **分类收紧**（`bec1543`）：**删除金额启发式**（`2.00–3.00 → 交通`、`中午 ≤100 → 餐饮`），无商户无关键词即未分类；关键词表补通用品类词。

### 实施中踩到并修掉的坑

- **千位逗号第一版引入回归**：只写逗号分支导致 `¥123456.78` 落空，被既有用例当场抓住；改成两条分支并存。
- **MessagingStyle 内层键是 `text` 而非 `EXTRA_TEXT`**（API 34 实测），按后者读会静默读空。
- **Java 字符类里 `[[` 被当成嵌套类**，正则初始化直接抛异常；须转义为 `[\[`。
- **诊断标题有「不得含正文词」的既有约束**，新事件名撞上「金额」被既有测试拦下，已改写。

### 验证

JVM **391** 个、instrumentation **71** 个全绿；`lintDebug` **0 问题**；`assembleDebug` 通过；模拟器安装启动冒烟无崩溃。未改 Room schema、备份、导入导出、预算、统计 UI、自定义分类与开发者声明。

**真机待验证**（详见设计文档 §16）：微信支付结果页的真实无障碍树里商户以什么形式出现、`[N条]` 的 N 语义、真实通知的 `FLAG_GROUP_SUMMARY` 位、微信是否会更新同一通知。在此之前 `WeChatPaymentResultExtractor` 与 `GroupedNotificationResolver` 都按「证据不足就不动手」实现。

---

# 自动记账权限入口统一（设置页）

前置提交 `09068be`。本轮只做设置页的权限入口与状态展示，**不碰自动记账底层**。

### 问题

自动记账的完整能力依赖两项权限：通知使用权发现交易、增强识别（无障碍）补通知里缺的商户与金额。但设置页把「通知访问权限」放在自动记账卡片顶部，把「增强识别（可选）」另起一张卡片放在页面下方——两项核心权限被拆到两处，用户看不出它们是一件事，也看不出增强识别是核心权限而不是可选配件。

### 做法

- 新增 `util/BookkeepingPermission.kt`：`BookkeepingMode{FULL,BASIC,UNAVAILABLE}`、`nextStep()`、`enableGate()`。**全是纯函数**，权限状态作为入参传进来——函数签名里根本没有「用户点过开启」这类输入，从结构上杜绝把点击记录当授权事实。
- 两项权限合成自动记账卡片顶部的「核心权限」组；卡片内改为 核心权限 → 总开关 → 来源 → 分类 四组，加 `GroupLabel` 小标题区分层级。
- 删掉独立的「增强识别（可选）」卡片；它的 app 侧开关移到「**使用增强识别**」，与「核心权限 → 增强识别」（系统是否授权）在命名上区分开，避免两个开关看着像管同一件事。
- 权限行**刻意不用 Switch**：两项权限都只能由用户在系统设置里开启，摆个开关会让人以为在这里就能拨。改用状态 chip + 箭头 + 整行可点。
- 删除 `SettingsScreen` 内私有的 `rememberAccessibilityEnabled`，提到 `ui/common/AccessibilityAccessUi.kt`，与既有的 `NotificationAccessUi.kt` 同一套 ON_RESUME 重读模式。

### 实测发现

**`ACTION_ACCESSIBILITY_DETAILS_SETTINGS` 那一级必然失败。** 它要求签名级权限 `android.permission.OPEN_ACCESSIBILITY_DETAILS_SETTINGS`，普通应用启动时抛 `SecurityException: Permission Denial: starting Intent { act=android.settings.ACCESSIBILITY_DETAILS_SETTINGS ... } from null (pid=11320, uid=2000) requires android.permission.OPEN_ACCESSIBILITY_DETAILS_SETTINGS`（API 34 模拟器）。实际落地的是 fallback 的 `ACTION_ACCESSIBILITY_SETTINGS` 总列表（`Settings$AccessibilitySettingsActivity`）。保留详情页那一级是为了少数未加限制的 ROM，`SecurityException` 的捕获就是接住它的——已把实测结论写进注释，避免后人以为是防御性冗余而删掉。

另外，`cmd notification allow_listener` 可用但 `disallow_listener` 在 `enabled_notification_listeners` 上的生效有延迟，冒烟时要重新读一次确认。

### 验证

- JVM **417**（0 失败、2 跳过）：新增 `BookkeepingPermissionTest` 10 条，覆盖 Case 1–6 与 8；Case 2（增强识别单独开着仍不可用）与 Case 6（基础模式允许保持开启、提示只弹一次）是重点。
- instrumentation **74**（0 失败、2 跳过）；`lintDebug` 0 error / 56 warning（classify 与 settings 包均无告警）。
- **Case 7 用模拟器冒烟**：JVM 无法断言，因为要改的是系统侧 `Settings.Secure` 而写它需要 `WRITE_SECURE_SETTINGS`，普通 instrumentation 拿不到。改用 `adb shell settings put secure enabled_accessibility_services` / `cmd notification allow_listener` 改系统侧，再切前台触发 ON_RESUME——未杀进程即刷新。截图覆盖 UNAVAILABLE / BASIC / FULL 三态、两个弹窗、按钮两种指向、两行整行点击。
- `assembleDebug` 通过，并解包 dex 确认 `BookkeepingPermission`、`basic_mode_notice_seen` 等新符号真的进了产物。

### 未改动

Manifest 未动（未新增任何权限）；Room version、迁移、备份格式、导入导出、预算、统计未动；capture / parse / enrich / correlate / dedup / classify / persist 全链路未动。`basic_mode_notice_seen` 存在 DataStore 的独立键上、**不进 `AppSettings`**，所以不改变备份 JSON 结构，也未新增 Room 字段。

---

## 2026-09-28 支付宝自动记账三方对比审阅（只审阅，不改业务代码）

> 执行：Claude Code（按用户指令记入本日志）。完整审阅：`docs/research/ALIPAY_THREE_WAY_REVIEW.md`。

### 审阅范围

误解记账 / SmartLedger / Seamless 三实现对支付宝链路十三层的对比：Capture → extras → grouped → Alipay 检测 → 完成态 → 金额 → 商户 → 无障碍 → correlation → dedup → pending → 分类 → 落库；以真实样本「你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付，点此查看详情。」为锚。

### 关键发现

1. **¥3.50 进待确认的根因已定位**：`TransactionPatterns.completionBound` 只在金额**前 24 字符**找完成态短语；免密/自动扣款模板的完成词「…的免密/自动扣款支付」在金额**后面** → `NeedsReview`（「金额前面没有完成态交易短语…」）。方向（支出）与金额（3.50）都已正确读出，只差这一道闸。
2. **SmartLedger 对同一通知静默丢弃**：`isStrictChatPayApp` 强制 `hasStrongPaymentSignal`，样本文本无「支付宝」字样且不中强信号表 → parse 返回 null，release 无任何痕迹；其支付宝正则表也匹配不上该模板（双重失败）。
3. **Seamless 自动入账**：「扣款」关键词即判 EXPENSE、第一个「元」即金额、商户为空、直接落库（±60s 同额去重），无完成态闸——「即将扣款」类通知会被记成已扣款（假阳性）。
4. **误解记账自身两处敞口（本轮新发现）**：COMPLETION 表里的裸「扣款」——推演「将于3月1日自动扣款50元」可过闸自动入账（未来时假阳性，「到账/入账」同险）；dedup 指纹含通知 key，「聚合摘要自带金额 + 子通知同现」存在理论双记敞口——均列入审阅文档 Phase 清单，**未拿真实样本前不动代码**。
5. **五层确认误解记账已更优、保留**：指纹唯一索引去重（时间窗方案会吞真实同额连续消费）、持久化待确认（SmartLedger 内存 20 条进程死即丢）、extras 全量提取、聚合 groupKey-only 无时间回退、无障碍只补不落库。

### 建议修改顺序（详见审阅文档 §6-§7）

Phase 1（下一轮）：真实样本入库 `samples/` → 免密/自动扣款模板的后缀完成态闸门 → 收紧裸「扣款」+「将于/预计/即将/待」负向词 → 回归。Phase 2：商户提取「你在{X}有一笔」。Phase 3：待确认噪声治理（先补失败类真实样本）。Phase 4：聚合双记敞口（先等真实聚合样本）。dedup / 无障碍边界 / 分类层 / 持久化层**不动**。

### 未改动

本轮零代码改动：AlipayParser / TransactionPatterns / PaymentVerbs / MoneyParser / NotificationProcessor / capture / 无障碍 / dedup / Room / 分类均未动；无新增依赖、权限或 schema。改动仅本文档与 `docs/research/ALIPAY_THREE_WAY_REVIEW.md`。真实样本正文目前只在审阅文档中，`samples/` 入库排在 Phase 1 第一步。

### 许可证

SmartLedger（MIT，© 2026 SmartLedger）与 Seamless（MIT，© 2026 Dyki）均已重新核验本地 LICENSE 文件；本轮未复制任何代码，不建立 THIRD_PARTY_NOTICES；未来实际移植按 `PROJECT_CONTEXT.md` 第 1 节执行（保留原版权行并登记）。

---

## 2026-09-28 支付宝链路修复实施（trace + 聚合预筛 + 免密模板 v2）

> 执行：Claude Code。基于 `docs/research/ALIPAY_THREE_WAY_REVIEW.md` 的审阅结论，按
> 「可观测 → 定位 → 最小修复」实施；Room/迁移/备份/导入导出/分类/预算/统计与微信、银行解析器零改动。

### 三个 commit

1. `chore: add debug payment pipeline trace`：新增 `AlipayTrace`（12 阶段 + 原因码），接线到
   `NotificationProcessor` 各决策点；只对支付宝来源且仅在调试模式写事件，detail 不含正文/商户/金额值
   （key 哈希前缀 + 字段存在清单 + 文本长度 + 金额候选数）。
2. `fix: process Alipay grouped notifications`：`paymentChildren` 预筛从「强信号+唯一金额」放宽为
   「唯一金额+非营销噪声」——支付宝完成词常在金额后面，旧预筛会整条滤掉「消费 ¥16」类子通知
   （摘要又无金额可解析 → 无痕消失）。微信回归全绿，放宽后的行为对照测试已固化。
3. `fix: recognize completed Alipay auto-pay`：新增 `AlipayRules`（支付宝专属，不碰全局词表）——
   免密/自动扣款完成模板 `你在{商户}有一笔{N}元…` → Success(HIGH, 带商户)；签约/授权/未来扣款/
   失败在金额前文 → Ignore；交易型灰区（无动词+唯一金额+非营销）→ NeedsReview 不再静默消失。
   真机样本入库 `samples/2026-09-28-alipay-350-mypay.txt`。`AlipayTrace.parseOutcome` 增加
   UNSUPPORTED_TEMPLATE（家族文案未被模板接住 → 真机可见）。

### 验证

- JVM **442**（0 失败；新增 25：trace 隐私/阶段映射、聚合新行为、¥3.50 fixture、未来态/失败态/签约拒绝、
  灰区/营销边界）；`cleanTest` 强制全量重跑，42 个测试类同一时间戳全绿。
- instrumentation **74**（0 失败、2 已知跳过；`autoledger_test` 模拟器实跑，真机重启后结果一致）。
- `lintDebug` 0 error；`assembleDebug` 通过；APK SHA-256
  `28b295599b2c9c44465932a74a3d35841b344e68e3704c9f90ca0bd8d4071dfd`（app-debug.apk，19,578,190 字节）。

### 真机验收（Phase 3，待用户执行）

OPPO Reno 10 上开「调试模式」→ 完成一笔支付宝支付 → 调试日志页看 `ALIPAY_*`：
有 `ALIPAY_NOTIFICATION_RECEIVED` → 沿阶段定位丢失层，精确修对应 gate；完全没有 →
Listener/ROM 层未送达，下一轮按证据加 bounded requestRebind（本轮无断连证据，按指令未加保活）。
若支付宝把支付结果只放应用内消息（通知层拿不到），进入 Phase 4 无障碍 fallback
（走 `PaymentEventCorrelator`，只补字段不直接落库，通知+无障碍同一笔只记一条）。

---

## 2026-09-28 自动记账权限模型收口

上一阶段的 `FULL / BASIC / UNAVAILABLE` 与 App 内“使用增强识别”形成了双重控制。本轮按最终产品语义收口：通知访问与无障碍增强识别都是自动记账基础系统权限，系统是否启用 `EnhancedCaptureService` 是增强识别唯一能力状态；App 只保留一个“是否使用自动记账”的业务总开关。

### 改动

- 删除设置页“使用增强识别” Switch、BASIC/FULL 文案与基础模式弹窗；状态改为 `READY / PERMISSION_INCOMPLETE`。
- 删除 `AppSettings.enhancedRecognitionEnabled`、`enhanced_recognition_enabled` 的读写、`basic_mode_notice_seen` 及 ViewModel 接口。旧 key 停止读取，不迁移；旧备份多余字段兼容忽略。
- `EnhancedCaptureService` 不再读取第二层增强状态。Android 未启用服务时系统不会绑定；启用后自动补充通知结果。自动记账总开关仍负责用户业务意愿。
- 用户第一次拨开总开关时保存意愿；权限未齐明确提示并进入下一项系统设置。撤销系统权限不会强制关掉总开关，重新授权后 ON_RESUME 自动恢复 READY。
- 审计 Notification、微信/支付宝/银行 Parser、correlator、dedup 与 pending：没有发现旧增强开关切换通知或转账路径的分支。未修改任何解析器、Room/Migration、备份格式、导入导出、统计或预算。

### 验证

- JVM 445（0 失败、0 跳过）；新增权限四组合、服务业务闸门、旧备份字段兼容测试。
- instrumentation XML 72（0 失败、2 个外部样本未打包的已知跳过）；通知管线、迁移与设备仓库测试全绿。
- `lintDebug` 0 error / 56 warning；`assembleDebug` 成功。
- Android 14 冒烟：页面只显示“通知访问权限 / 增强识别权限 / 自动记账”；不存在“使用增强识别 / 基础模式 / 完整模式”。撤销无障碍后显示“权限未完整”且总开关保持，恢复后无需额外操作即回到“准备就绪”。通知行进入通知访问设置；无障碍行进入通用无障碍设置 fallback。
- APK：`app/build/outputs/apk/debug/app-debug.apk`，19,428,307 字节，SHA-256 `499975BE5B974C93AF1CCB20272A9AC2B37237CFEF5505E7641F8001D900499A`。

---

## 2026-09-29 商户字段独立展示 / 商户补全两条顺序 / 支付宝噪声过滤

本轮三个目标来自同一条真机反馈：一笔 ¥24.90（实际是麦当劳）只显示「未分类账单」，两条支付宝
通知（`点餐用上，还能省一笔`、`昨日银行卡有支出，点此去查明细`）进了待确认。三个 commit 分别对应。

### 1. 账单把分类与商户分开（`bcf3dd7`）

- 明细行原先在商户为空时依次退回备注、**分类名**、`未分类账单`——分类本来就有左边的色块和右侧小字，
  再拿它填商户位只会让人以为读到了商户。现在白色区域显示 商户 → 备注 → **`待补充商户`**（占位文案，
  **不写入数据库**），占位时用弱色。长名 `maxLines=1 + Ellipsis`，金额列不受挤压；展开详情看全。
- 清空商户是**用户动作**，不是空字段。只看 `merchant IS NULL` 分不开「没人补过」与「用户要它空着」，
  于是自动补全会把名字填回去。新增 `merchantEditedByUser`（Room **v13→v14**，`INTEGER NOT NULL DEFAULT 0`），
  改过或清空过即置 1，`fillMerchant` 与 `PaymentEventCorrelator` 双双跳过。只改金额（商户位原样提交）
  不算动过。备份 `databaseVersion` 区间放宽到 10..14，新增 v13→v14 迁移测试。
- 来源显示可读名：`PaymentParser.displayName`（微信/支付宝/银行）+ `SourceName`，界面与 CSV 导出共用；
  技术包名留在调试日志页。

### 2. 商户提取按证据分档、页面两种顺序都能补（`b85c490`）

- **提取**：旧规则要求整页只有一条像名字的行，且含数字/括号一律排除——真实结果页有商品名、门店名、
  支付方式，真实店名又常是 `7-11便利店`、`肯德基(天河路店)`。改为四档：显式标签同行 → 标签与值的
  子/兄弟关系 → 品牌+门店的结构化合并（`遇见小面`+`天河分店`，须紧邻同父且后段真是门店后缀）→
  唯一的弱候选。**档内两个候选仍然放弃**。日期/时间/金额/单号/长数字串仍不是名字；按钮与推广词不是名字。
- **顺序 B**：`MerchantEvidenceStore`（内存、上限 16 条、10 分钟、认领即消费、候选不唯一不补、进程重启即丢）
  存「页面先到」的商户，`TransactionRepository.save()` 在账单入库那一刻认领并重新分类——通知后到时页面早已关闭，
  等不到第二次回调。证据路径失败一律吞掉，绝不影响入账。
- **旧页面不再串账**：事件时间不再用「现在」，改为读页面上**显式标注**的付款时间；与当前相差超过匹配窗口
  就按旧页面忽略。匹配同时要求方向一致（支付页是支出，不能补到同额收入上）。
- 增强识别的计数类诊断（`MERCHANT_NOT_EXTRACTED` / `MERCHANT_EVIDENCE_STORED` / 补全成功/未匹配）改由
  **调试模式**控制而不是 Debug 构建；含页面原文的节点转储仍然只在 `BuildConfig.DEBUG`。

### 3. 支付宝噪声退出待确认（`a44b36f`）

- 先验证当前版本是否仍复现：`昨日银行卡有支出，点此去查明细` **仍然复现**——有方向词、没有金额，
  旧逻辑把「没有读到金额」当成「有一笔账等用户补金额」。改为：**完全没有金额形态、也没有任何完成态证据**
  → Ignore。金额歧义、金额不与动词绑定、被截断但写了「已完成」的真实回执仍然进待确认。
- `点餐用上，还能省一笔` 在 v2 用截图可见正文**已不复现**（无方向词即 Ignore）。它在 v1 进待确认说明
  解析器读到的文本里还有一个方向词，而截图看不到 title（截图只有入库保存的合并正文）。样本按
  「截图可见原文 / 未知字段」分别记录，测试对 title 取四种可能值分别断言，不猜它是什么。
- 新增 `AlipayNoise`（**只作用于支付宝来源**）：推广词表 + 汇总判定。两条护栏——完成态短语一律优先
  （真回执带广告尾文不能整条丢），金额被交易动词绑定（`消费 ¥16`）时不按「提醒」丢弃。合计词
  （累计/合计/汇总/总额）即使带金额也 Ignore；入口词（账单/明细/点此查看）需要时间范围词 + 无绑定金额，
  因为 `点此查看详情` 就在已验证的真机样本里。`支付宝消费券立减 ¥10` 从「进待确认」改为 Ignore。
- 聚合摘要路径未动：子通知枚举与逐条解析照旧，摘要无金额不会连带吞掉真实付款子通知。
- `AlipayParser` v3；trace 新增 `PROMOTION_FILTERED` / `SUMMARY_FILTERED` / `NO_COMPLETION_EVIDENCE`，
  真机日志能区分「被哪一类规则丢掉」而不是只有一句「未记账」。

### 验证

- JVM **488**（0 失败、2 跳过；基线 445）；instrumentation XML **77**（0 失败、2 外部样本跳过；
  基线 75）——新增 `migrate13To14`、`migrateFrom1To14`、真实 Room 上的「清空商户不被补回」与
  「页面先到、账单后到认领商户」，以及**经由完整管线 + 真实 Room 跑两条截图样本**（既不建账单也不建待确认）
  和正向的免密模板入账。
- `lintDebug` 0 error / 56 warning；`assembleDebug` 成功。
- **真实升级验证**：`git worktree` 从 `80673fa` 构建 v13 APK → 模拟器建库（`user_version=13`，2 笔老账）
  → 覆盖安装本版 → `user_version=14`、老账与分类原样保留、`merchantEditedByUser` 全为 0、进程存活、
  `AndroidRuntime` 无输出。
- 模拟器界面验证（`docs/verification/2026-09-29/`，注入数据）：`[餐] 麦当劳`、`[账] 待补充商户`、
  长店名不挤金额；展开详情显示「商户 麦当劳 / 来源 微信」；在编辑弹窗里**真实清空**商户后
  `merchantEditedByUser=1`、行显示「待补充商户」且分类保留；待确认页显示「来源 支付宝 · 解析器 alipay v3」。
- **未验证**：真实微信支付结果页的 UI 树（提取规则仍是合成树单测 + 旧页面忽略策略）、支付宝噪声规则的
  真机投递、增强识别端到端。**不把合成测试说成真机兼容。**
- 顺手记一笔：`MigrationTest.migrateFrom1To14WorksInOneRun` 会删除并重建**应用自己的**数据库文件
  （`targetContext.getDatabasePath`），所以连着跑 instrumentation 会清掉模拟器上的演示数据。
  这是既有行为，本轮未改，但真机上跑 instrumentation 前要知道。

---

## 2026-09-29 自动识别修复（一）：支付宝交易句式、聚合筛选、微信页面读取、日志体系

本轮针对同一批真机问题分四步推进（三个 commit + 自查修正），第五、六步（日志文件导出、
旧待确认重新识别）在后续小节。**Room v14 → v15。**

### 1. 支付宝：已验证交易句式白名单 + 删掉宽泛兜底（`924fe7c`）

**根因**：截图样本「你有一笔12.70元的支出，领最高2.7元满5元提现」里有三个金额。按「整条
文本里唯一的金额」打分时，推广用语（领/最高/满）离 2.7 很近，让 2.7 和 12.70 打成平手，
解析器报「存在多个金额」→ 进待确认，正确金额 12.70 就这么丢了。

**改动**：`AlipayRules` 变成**已验证交易句式白名单**——`你在{商户}有一笔{金额}元的免密/自动扣款支付`
（真机样本）与 `你有一笔{金额}元的支出`（本轮截图样本），**金额只从句式内部取**。

- **逐字段匹配**（title / text / bigText / textLines / messages 各自独立），绝不跨字段拼句：
  `title=你有一笔` + `text=12.70元的支出` 必须匹配不上——拼接结果会造出通知里根本没有的交易。
- 同一句在多个字段重复 → **按金额去重算一笔**；两条句式给出**不同**金额 → 保留歧义，
  不任意挑一笔。
- 条件句 / 示例 / 未来扣款 / 失败语境里的句式 → `NON_COMPLETED_CONTEXT`，不入账。
- 推广尾文不是商户（句式里没有商户位就是 null）。

**删掉的宽泛兜底**：旧的「没有交易动词、但有唯一金额 → 待确认」放行了
`59元/年起，保意外、医疗、重疾，全方位守护` 这类报价，逼用户补一笔不存在的账。
现在**没有交易证据就是 Ignore**；唯一保留的待确认是「有完成态证据、但读不出方向」——
那是字段缺失的真交易，不是一个数字。

`ParseResult` 新增可选 `code`（微信/银行解析器不填），`Ignore` 的原因码分层：
`PROMOTION_FILTERED` / `SUMMARY_FILTERED` / `UNSUPPORTED_TEXT` / `NON_COMPLETED_CONTEXT`。
`59元/年起` 如实记为**未支持的文本**而不是「已确认广告」——把所有未知都声称为广告，
等于让这份日志在真出问题时撒谎。AlipayParser → v4。

### 2. 聚合：子通知不再被「唯一金额」预筛吃掉（`435105b`）

旧筛选要求整条子通知文本有唯一金额，于是「真实付款 + 多个推广金额」的子通知**在到达解析器
之前**就被丢了。现在聚合与解析器共用同一份交易证据：命中交易句式的子通知一律放行，
`needsChildren` 同理——摘要自身恰好一笔就不展开，多笔或汇总则展开（不能强行当成一笔）。

「没有子通知」原本混着三件事：系统读取失败 / 同组确实没有 / 有但被筛掉。现在分别记
`GROUP_SUMMARY_READ_FAILED` / `GROUP_SUMMARY_EMPTY` / `GROUP_SUMMARY_CHILDREN_FILTERED`，
诊断细节带兄弟数与按原因分类的筛除数（数字加得起来）。子通知可能晚到 → **有上限的短暂重试**
（2 × 400ms，可注入），不轮询。三种情况下摘要自身都会再走一遍解析器——静默什么都不做最糟。

### 3. 微信支付详情页：读取节奏 + 补字段或补记（`31b5590`）

- **`PageReadGate`**：300ms 内的重复事件合并成一次读取，读取期间的事件丢弃，不并发读树。
- **窗口重新确认**：空窗口有上限重试（3 × 120ms）→ `PAGE_EMPTY`；切走微信**立即静默停止**；
  读取抛异常 → `PAGE_READ_FAILED`（跨进程调用在服务断开时会抛）。
- **提取增强**：状态（完成/失败/待付款）、显式标注的交易时间、显式交易单号；
  **无货币符号金额**（`-36.80`）在支付详情页上下文里可识别——但排除紧跟单号/尾号/余额/日期
  的数字、排除时间戳与 `26.09.28` 这类日期、排除整数（页面上到处都是），且形态唯一才认。
  符号不是方向：金额存正数，方向由上下文决定。
- **按页面交易时间对齐**（不是按打开时间）：有对应账单 → 补缺失字段（只补空、尊重用户改过/
  清空的商户、不动已确认分类）；没有账单 → 存商户证据等通知认领，并在**有标注交易时间**
  时生成待确认补记（页身份 = 单号，否则金额+交易时间 → 幂等）。**没有标注时间就不补记**——
  拿打开时间充数会造出一条错日期的待确认。
- **三种到达顺序不重复记账**：通知后到时，`save()` 会收掉同来源同额同交易时间窗口的页面补记
  （`PENDING_SUPERSEDED`），通知自己产生的待确认不受影响。
- 诊断补全五类：页面为空 / 读取失败 / 格式未匹配 / 商户不明确 / 账单关联失败，
  另加「不是完成状态」「已生成补记」「证据不完整」。

### 4. 日志体系：四个数字、分组、合并、保留（`0f431ba`，Room v14 → v15）

**根因**：页面渲染 200 行就显示「共 200 条」（库里有 300），复制又只取那 200 条——
**用列表长度冒充总数**。

- **四个数字分开**：数据库 `COUNT(*)` / 筛选范围 `COUNT` / 页面已加载 / 导出实际写出行数。
  分页用 `LIMIT/OFFSET` + 「加载更多」，不靠把常量调大。
- **按一次处理过程分组**：`captureId` 串起通知行与它产生的阶段事件，展开看各阶段；
  同 key 的更新顺次记 `version`（不覆盖）；子通知带 `parentId` 挂到摘要下。
  **通知标识 ≠ 交易标识**写进了实体与分组的注释里。
- **合并只合并完全相同的内容**：重复诊断/空节点 → 一行 + `dedupCount` + 首次/最后时间；
  不同内容指纹不同，绝不并（真实付款不会被降噪吃掉）。
- **三个保留上限 + 体积上限**（界面原样显示）：最近 7 天、最多 10,000 条、页面诊断 500 条、
  单字段 4,000 字符（截断打标 `truncated`，导出要如实标注）。上限可注入，测试才能在几秒内验「超限就剪」。
- **清理记账**：单行 `debug_log_meta`（写在日志表**外面**——清理会删行，把「删了多少」写进
  被删的表里下次就把自己删了）；旧版本清理的数量**永远显示「未知」**，不补算。
- **开关说明改成真实行为**：微信未命中关键词只留结构+一条提示；支付宝/银行卡通知与阶段
  诊断**始终保存正文**（否则「这条推送为什么被忽略」查不到证据）；普通聊天内容不因此默认保存。
- 迁移测试：`migrate14To15` 验老日志不丢、新列取默认值、`firstSeenAt` 由 `createdAt` 回填。

### 验证（截至本小节）

- JVM 539（0 失败、2 跳过）；instrumentation 首轮 93 项中 1 项断言口径写错（清理条数是
  「最近一次」而非累计），修正后该类 13 项全绿。
- 详细测试与交付说明见「(二)日志导出 / 旧待确认重新识别」小节（同日稍后追加）。

---

## 2026-09-29 自动识别修复（二）：日志文件导出与旧待确认重新识别

接上一小节的 1–4 步，这里是 5–6 步与最终验收。

### 5. 「导出日志」文件导出（commit `2dcd427`）

入口 `导出日志 → 选择保存位置 → 保存完成`，走项目已有的 SAF + FileProvider（`ImageSharing.shareFile`
复用 `.exchange` authority，`exchange_paths.xml` 增加 `cache-path debug_logs/`，**没有申请任何权限**）。

- **快照口径**：导出开始时先记 `COUNT(*)` 与 `countFiltered` 进头部；按 `postTime DESC, id DESC`
  分批 400 条 OFFSET 拉取并**按主键 id 去重**——新增行会把后续行推后导致 OFFSET 重取，去重消除重复；
  清理只删最旧行，未读尾部变少由尾部如实反映。**头尾两个数字口径不同、各自标注、互不冒充。**
- **头部**：应用版本、构建标识（versionCode + 打包时间）、解析器版本、开关、导出范围与筛选、
  快照口径、分组说明、截断说明。
- **正文**：`--- 组 i/n · 时间 · 来源 · 识别结果 · n 行 ---` → `[通知]` 行（含 captureId 等取证字段，
  `truncated=true` 时行头与正文两处标「（已截断）」）→ 该组各阶段按时间正序。
- **尾部**：`=== 结束 ===` + **实际导出条数：K**（写一行 +1 的纯写入计数）+ 与头部口径的差异说明。
- **失败与取消**：未选位置 / 主动取消 → 「已取消」（取消时写「文件不完整」标记）；
  IO 异常 / 空间不足 → 失败原因，**绝不显示成功**；离开页面由 `viewModelScope` 取消（页面已无处提示）。
- **构建标识**：新增 `BuildConfig.BUILD_TIME_MILLIS`；同时 `versionCode 7→8`、`versionName 0.6.0→0.6.1`
  ——同 versionCode 的两个包，系统与用户都分不出装的是哪个。
- 「复制摘要」改名「复制摘要（非完整）」，说明点明完整日志走导出。
- 9 个单元测试（头部字段齐全、尾部用写入数而非 countFiltered、截断标注、分组顺序、
  IO 失败不得报成功、取消不算成功、901 行 OFFSET 平移不重不漏等）。

### 6. 旧待确认「重新识别未处理项」（commit `9b38a4f`）

`PendingRecheck.compute()` 只读重判：只用 `rawNotificationText`，**不看行上旧的 reason /
parserId / parserVersion**，标题不编造，空原文直接进「缺少原文，无法重新判断」。
四组标签直接给结论：**可补全为账单 / 识别为应忽略的广告汇总 / 仍然无法判断 / 缺少原文**。

识别值只作为确认对话框的**初值**；行上已有金额与识别值**并排显示**，一致用灰字、不一致用红字，
都写明「识别结果不会自动替换它」——只有按下确认才写库。重复识别幂等、不回写待确认行。

确认走 `confirmPendingIfNew`：入账前查同源同额 ±5 分钟的正式账单，**指纹不同 → 报「已在账单中，
未重复入账」并保留待确认**（那可能是另一笔，替用户删行等于替他做决定）；指纹相同（同一条通知）
交给既有唯一索引收尾。原卡片的确认/忽略路径保持原样，Room schema 未动。12 个单元测试。

### 最终验收

- JVM **560**（0 失败、2 跳过）；instrumentation **93**（0 失败、2 已知跳过）；
  lint **0 error / 56 warning**；`assembleDebug` 成功。
- **真实升级**：worktree 构建的 v14 APK（`bcf3dd7`）在模拟器建库并播种 2 条日志 + 1 笔账单 →
  覆盖安装本版 → `user_version=15`、老日志与账单原样保留、`firstSeenAt=createdAt` 回填、
  `debug_log_meta` 存在、进程存活、`AndroidRuntime` 无输出；验证后已移除 worktree。
- **模拟器界面**（`docs/verification/2026-09-29/`）：日志页（四计数、保留策略、清理记录、分组、
  筛选）、导出对话框与 SAF 保存、**导出结果条（误解记账_调试日志_2026-09-29.txt · 实际导出 6 条 · 3.8 KB）**、
  导出文件回读（头部 `应用版本：0.6.1（versionCode=8）`、`解析器版本：bank=1，alipay=4，wechat=2`、
  尾部 `实际导出条数：6`、4 个分组）、待确认页重新识别四组结果、设置页两处过期说明已修。
- 顺手修掉的两处：`formatBytes` 的默认 Locale（可能把 3.8 KB 显示成 3,8 KB）；
  无筛选时不再重复显示「筛选 N 条」。

### 明确仍未验证（不要当成已通过）

真机上的句式命中率与字段形态、聚合子通知重试窗口是否合适、数千条日志的导出表现、
`-36.80` 无货币符号金额在真实微信详情页的字段形态、无障碍端到端。**模拟器与单元测试通过 ≠ OPPO 真机支付已通过。**

---

## 2026-09-29 自动识别收尾（三）：支付宝句式与商户、红包权益、支付宝页面、日志导出交付

### 先复现，再改

新增样本入库 `samples/2026-09-29-alipay-expense-claims-and-benefit.txt`（火车票 43.00/50.95、
红包权益、以及原有的 12.70 与真机 3.50）。先写测试看现状：43.00/50.95 走的正是 v4 的
`expense_claim` 句式（已能入账，本轮补上回归与管线级验证）；`你有淘宝闪购5元红包今晚失效`
在 v4 下**仍可复现**误判——`PaymentVerbs` 把「红包」当收入动词、金额 5.00 唯一、无完成态证据，
于是进了待确认。为此专门写了一条「根因锁定」测试：断言这条通知的**方向确实是收入、金额确实唯一**，
说明修的不是这两件事（把「红包」从收入动词里删掉会弄坏真实的现金红包收款），
而是**权益提醒的准入条件**。

### 权益提醒 vs 广告 vs 未支持文本

`AlipayNoise` 现在三类分开：`PROMOTION`（劝你花钱）、`SUMMARY`（历史汇总/提醒）、
`UNCLAIMED_BENEFIT`（你有权益没用）。判定顺序把**权益放在最前**——「红包/优惠券/积分」同时躺在
通用噪声表里，先判权益才能让诊断说出「这是没用的权益」而不是笼统的「这是广告」。
完成态词表补了 `已收到 / 已领取 / 已入账`，真实收款不受影响。

### 商户提取的三档与两条禁令

句式自带 → 同字段标签 → 全通知唯一标签；两个标签放弃。禁令：渠道名/系统服务名不算商户；
包名不算（含小数点，以及**标签值被小数点截断成 `com`** 的情况——这是测试抓出来的）。
无证据保持为空，不按 43 元猜铁路。

### 支付宝页面（无障碍）

新提取器 + 共享证据类型；服务按包名分派并各自遵守监听开关；读树前核对当前窗口包名；
`packageNames` 加入支付宝。补全链路完全复用，没有第二条入账路径。13 条合成树测试
（含 `-36.80` 无符号金额、商品名里的「收入」不改方向、支付宝/余额宝不当商户、失败/待付款不补）。

### 日志导出：两条缺陷

1. `truncated` 漏算 `extras` 等字段 → 砍掉的内容会被当成完整原文；
2. 写入失败（磁盘满/描述符失效/取消）留下的半截文件不声明「不完整」，只有主动取消才声明。
两条都修了，并做了**反向验证**（把修法临时还原，对应测试立刻失败）。
11 条真实 Room instrumentation 测试覆盖 201/301/5,000 条、分批边界、并发写入与清理、
筛选口径、截断、失败与取消；5,000 条实测 2.3 秒、无漏无重。

### 交付

0.6.2（versionCode 9）；设置页「关于」显示版本/内部版本/构建时间；`tools/package-apk.ps1`
从 APK 自身读版本做唯一命名并记录 SHA256；`dist/` 不入库。模拟器实测：0.6.1(8) 覆盖升级后
数据保留、关于页与导出头显示同一构建标识、导出尾部实际条数与写入数一致。

**重要操作警告（本轮实测）**：`connectedDebugAndroidTest` 跑完会**把 App 从设备上卸载**，
应用数据目录随之消失。现有测试本身不碰真实库（都用 in-memory Room，只有 `MigrationTest`
按路径建 `migration-test.db`），但**不要拿装有真实账单的设备跑 instrumentation**，
先备份或换测试设备。
