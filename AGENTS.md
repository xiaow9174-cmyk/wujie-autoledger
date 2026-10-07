# AGENTS.md

AutoLedger —— Android 自动记账 App。本文件是接手指南，只做导航；**细节以 `PROJECT_CONTEXT.md` 为准**。

---

## 1. 先读 `PROJECT_CONTEXT.md`

项目根目录的 `PROJECT_CONTEXT.md` 是本项目**跨会话交接的唯一权威文件**（当前写到第 23 节）。接手任何工作前先完整读一遍：项目目标、技术栈、项目结构、已完成功能、已验证 vs 未验证、后续计划、架构决策、踩过的坑、按日期排列的变更记录都在里面。本文件**不重复**它的内容。

**硬性维护规则（用户明确要求，不需要等他提醒）：每完成一个重要开发阶段，必须主动更新 `PROJECT_CONTEXT.md`。**

需要同步的内容：已完成功能、验证结果、APK 路径与哈希、未验证项清单、下一步计划、新踩的坑、新架构决策。

**第 5 节（当前 APK）和第 6 节（已验证 vs 未验证）最容易过期，每次都要核对。** 新增一个阶段时在末尾追加一节，格式照第 12～17 节。

## 2. 项目目标

用户在微信支付扣款后，App 通过 Android 官方的 `NotificationListenerService` 读取微信支付通知，自动提取金额与时间、生成账单，并给出分类建议。

### 硬约束（不可违反，出自第 1 节）

- **不使用**任何破解微信、Hook 微信、读取微信私有数据库、逆向微信、无障碍模拟点击的方式
- 只通过官方 `NotificationListenerService` 获取用户已授权访问的通知
- 所有交易数据**仅保存在本机**，不上传通知内容
- 不请求与核心功能无关的权限
- 正式模式只处理**允许列表**内的支付来源（当前只有 `com.tencent.mm`）

### 最重要的一条事实

**微信支付通知里没有商户名**——而且扫商户码付款也没有（真机实测，第 4 节）。所以「按商户名自动归类」这个原始设计行不通，现在改为用**金额 + 时段 + 重复模式**推断分类。

**推论：分类永远是「推断」，不是「事实」。** 所以系统给出的分类必须标为「推测」，用户确认后才算已确认，两者在界面上必须长得不一样。用户对「静默产生错误数据」有明确反感——这也是他当初坚持拿到真实样本才允许写解析规则的原因。任何时候都不要让推测看起来像已确认的数据。

### 开源复用政策（2026-09-28 起）

旧「任何借鉴默认独立实现 / 禁止照搬」原则**已废止**。现行政策全文见 `PROJECT_CONTEXT.md` 第 1 节，要点：功能优先、许可证合规；已确认 MIT 的项目（SmartLedger / Seamless）允许阅读、参考、局部复制、移植、改写并整合进误解记账，但必须先核实许可证、保留原版权与 License 记录（首次实际复用时建 `THIRD_PARTY_NOTICES.md`）、适配现有架构、经真实样本与回归验证后单独提交。GPL/AGPL/许可证不明/无许可证的代码不直接引入；研究文档中的【C】级清单（无障碍采集等）与硬约束冲突，依然不得采用。

## 3. 构建与测试

本机环境**已经搭好**（JDK / SDK / Gradle / AVD 都在，环境变量已设）：

| 项 | 路径 |
|---|---|
| JDK 17 | `C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot` |
| Android SDK | `C:\Android\Sdk`（adb 在 `platform-tools`） |
| AVD | `autoledger_test`（Pixel 6 / Android 14），已有 WHPX 加速 |

```powershell
$env:JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot"
$env:ANDROID_HOME="C:\Android\Sdk"
cd D:\autoledger
.\gradlew.bat testDebugUnitTest   # 单元测试，当前 51 个
.\gradlew.bat assembleDebug       # 构建 APK
```

产物：`app\build\outputs\apk\debug\app-debug.apk`。**每次重新构建哈希都会变，记得同步更新第 5 节。**

JVM 单元测试不需要设备；另有独立 androidTest 通知处理链测试，见第 23 节。Room 的 DAO / DB 在 JVM 上跑不了，所以仓库层测试用假 DAO，建表与迁移靠在模拟器上真实跑升级来验（见下）。

## 4. 当前状态（2026-09-22）

链路已打通：通知 → `PaymentNotificationParser` → `transactions` 表 → 账单页 → 分类建议与学习。Room 已到 **v4**。git 仓库已初始化（分支 `main`，无远程），最近提交见 `git log`。

| 部分 | 状态 |
|---|---|
| 通知捕获 + 调试日志 | 完成 |
| 解析（金额） | 完成，12 个单测 |
| 交易落库 | 完成，Room v4 |
| 账单页（汇总 / 按日分组 / 展开明细 / 筛选） | 完成 |
| 分类建议与从修正中学习 | 完成，7 个单测 |
| 统计页 | 完成，按月及分类状态汇总 |
| 分类规则的查看与删除界面 | 完成，设置页可查看/删除，显式勾选学习 |
| 账单页的金额 / 商户编辑、删除 | 完成 |
| 去重的完整策略 | 部分（只有 `fingerprint` 唯一索引） |

**下一步**（详见第 8 节）：按 docs/真机验收.md 用最终 APK 补真机样本与完整链路验收。规则、统计、编辑已完成；规则命中仍为推测，旧版来源不明的数据待复核。

另有一条**待验证的线索**在第 4 节末尾：微信支付的**聊天消息**里到底有没有商户名（用户自己在微信里翻一笔付款记录即可确认，不用麻烦别人）。三种结果对应三条不同的路，结论会决定现在这套金额 + 时段方案是「约束内的上限」还是「临时方案」。

## 5. 必须知道的坑

这些都在第 11 节有完整记录，这里只列最容易重复踩的：

1. **用户没有 Android 设备。** 真机测试只能委托朋友代测（建议让他扫用户自己的微信收款码付小额，零成本，钱回到用户账户）。模拟器装不了微信，而 `cmd notification post` 发出的通知来源包名固定是 `com.android.shell`，不在允许列表内——所以**「真实微信通知触发」这条路径至今没有跑通过**。账单页和分类的界面验证都是靠直接往数据库插数据做的，**这不等价于端到端跑通**。

2. **`exportSchema = false`，所以编译通过说明不了 Room schema 是对的。** 改动实体或迁移之后必须真实跑一遍升级验证：用 `git worktree` 从旧 commit 构建出旧版 APK（不动工作区），装旧版建库、再 `adb install -r` 覆盖装新版，确认 `user_version` 正确、表与索引齐全、进程不崩、logcat 无 `IllegalStateException`。第 15、17 节用过两次这个办法。

3. **迁移 DDL 必须与实体逐列等价，包括默认值。** 例如 `userConfirmed` 是 `INTEGER NOT NULL DEFAULT 0`，实体上对应 `@ColumnInfo(defaultValue = "0")`；两边差一点，Room 会在校验阶段抛异常让 App 起不来，而编译期完全看不出来。

4. **金额一律用 `BigDecimal`**，落库经 TypeConverter 转成字符串。禁止 Float/Double，也**禁止在 SQL 里对金额求和**（列是 TEXT，`SUM` 无效会出浮点误差）——汇总在 Kotlin 里累加。

5. **不要凭空假设微信通知的格式。** 第 9 节完整保留了这条教训：真实格式和当初每一种合理猜测都不一样。

6. **源码文件不要带 UTF-8 BOM，也不要混入不可见控制字符。** 曾经在 `DebugLogRepository` 的指纹函数里混进过一个 U+0001，肉眼完全看不出来，最后靠逐字符 dump 才定位到（第 11 节踩坑第 3 条）。指纹实现现在已抽到 `util/Fingerprint.kt`，只有一份。

7. **`samples/` 目录不要删。** 里面是真实通知样本原文，是解析器测试用例的唯一来源。

8. **`connectedDebugAndroidTest` 跑完会把 App 从设备上卸载。** 这是 AGP 的行为，不是某个测试
   写的 SQL 造成的：测试自己都用 in-memory Room，只有 `MigrationTest` 按路径建 `migration-test.db`。
   后果是**应用数据目录随卸载消失**——不要拿装有真实账单的设备跑 instrumentation；
   模拟器上的演示数据也每次都会没，需要就重新装包再播种。

9. **`tools/package-apk.ps1` 必须带 BOM 保存。** Windows PowerShell 5.1 对无 BOM 的 `.ps1`
   按 ANSI 读取，脚本里的中文会变乱码并直接解析失败（报「字符串缺少终止符」这类离题错误）。
   用编辑器保存为「UTF-8 with BOM」，或 `io.open(path, "w", encoding="utf-8-sig")`。
   用 `python -c` 生成脚本时特别注意这一条。

## 6. 提交约定

仓库现有提交用的是 conventional commits、英文小写前缀（`feat:` / `fix:` / `docs:` / `chore:`），正文讲**为什么**。作者身份是仓库级 git 配置，不用改。

**每次提交前确认没有把 `app/build/` 带进去**——`.gitignore` 已修好，但改动 `.gitignore` 时容易再犯错（原来的 `/build` 是根目录锚定写法，漏掉了 `app/build/`）。
