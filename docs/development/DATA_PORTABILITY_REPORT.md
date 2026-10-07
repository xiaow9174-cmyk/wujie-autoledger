# 误解记账 0.6.0 数据迁移交付报告

2026-09-26，项目 `D:\autoledger`。本轮完整功能已实现，包含用户追加的手机端Excel导入；不是由AI代用户处理数据。

## 1. 文件改动

新增核心代码集中在 `app/src/main/java/com/autoledger/portability/`：

- `ExchangeModels.kt`、`ExchangeFiles.kt`、`ExchangeDao.kt`：统一模型、SAF流与专用事务接口。
- `CsvCodec.kt`、`CsvTransactionExporter.kt`：标准CSV导出。
- `BillImageExporter.kt`、`ImageSharing.kt`：数据绘图、分页、相册与系统分享。
- `BackupFormat.kt`、`BackupManager.kt`、`BackupRestoreManager.kt`、`RestoredSettings.kt`：版本化备份与原子合并恢复。
- `WorkbookImportReader.kt`、`CsvImportEngine.kt`、`CsvColumnDetector.kt`、`ImportDateParser.kt`、`BillImportAdapters.kt`、`ImportDuplicateDetector.kt`、`ImportRepository.kt`：XLSX/CSV解析至Room的完整流程。
- `ui/backup/`新增 `DataBackupScreen`、`ImportBillScreen`、`ImportPanel`、`DataBackupViewModel`。

修改Settings入口、导航、Manifest/FileProvider白名单、AppDatabase/schema11、AppSettingsRepository、MoneyParser、应用版本和Gson依赖。新增9个JVM测试文件、3个Android测试文件，扩展迁移测试；日志和兼容矩阵同步维护。完整文件清单可用 `git diff --name-only f9c41ba HEAD`查看。

## 2. 入口与用户操作

**设置 → 数据与备份 → 导入账单（ImportBillScreen）→ 选择文件 → 自动识别 → 预览 → 确认导入。**

来源可选自动识别、微信、支付宝、Excel / CSV；其他记账来源带“通用映射”标识。文件直接通过Android Storage Access Framework读取，不要求整机存储权限，也不要求复制文件到App私有目录。所有数据处理在手机本机完成。

## 3. 账单长图

1080px宽PNG，最多32笔/张，单张最大5218px，逐张释放Bitmap；深绿色、奶油白，展示范围、收入/支出/退款/结余、完整自然月预算、分类Top5与占比、流水。推测分类标注“推测”，不包含数据库ID、通知包名、Debug信息。支持预览、逐页SAF保存、Android29+批量保存相册与系统Share Sheet。

模拟器真实生成2笔人工数据图片并视觉核对；相册保存、系统分享面板通过。158笔分页测试生成5张、尺寸均符合限制。[人工测试长图](../verification/2026-09-26-portability/bill-image-smoke.png)。

## 4. CSV导出

UTF-8 BOM，9列：交易时间、交易方向、金额、分类、商户/对方、来源、备注、记账方式、创建时间。标准十进制BigDecimal、稳定日期、双引号/逗号/跨行转义；支持本月、上月、本年、自定义日期。通过SAF保存，已从手机导出文件核验BOM及2条流水。

## 5–7. 完整备份及恢复

`.wjbackup` 是ZIP内11个JSON，**backupFormatVersion=1**，manifest记录应用名、版本、数据库版本、时间、数量和每文件SHA256。当前备份数据库版本11，兼容本格式的10–11元数据。

覆盖交易、待确认、12个内置分类字典、预算、金额时段规则、商户学习、自动归类规则、预算预警规则、预警触发历史与用户设置。当前无独立账户、标签、自定义分类表。剥除通知原文与通知标识，不包含调试日志、缓存、APK。金额序列化为十进制字符串。

恢复前校验版本/文件清单/校验和/数量/实体字段/关联，展示日期和数量；**用户确认后合并**。不清库，不默认替换历史。相同指纹账单、同月预算、同键商户及金额规则保留本机值；插入数据重映射交易关联和预警规则ID，预警历史随规则关联恢复。界面可选择是否恢复设置。

所有写入同一个Room事务；失败整体回滚。为使设置也具备原子性，v11新增`restored_settings`，恢复后该单行成为设置权威值；后续设置修改也写该行，未恢复的安装继续使用现有DataStore。该设计不会在恢复过程中触发自动学习或预算预警。

手机SAF实际导出备份，11个JSON的SHA256全部匹配；从该文件恢复后“新增0、保留2”。另有空库完整恢复与中途失败回滚的独立数据库测试。

## 8–10. 导入、映射和去重

统一链路：SAF流 → CSV或Workbook → Sheet/真实表头 → ImportAdapter → CanonicalImportTransaction → 预览/分类映射/去重 → 确认 → ImportRepository事务写入Room。

读取、解析、查重和写入在Dispatchers.IO执行，界面显示状态和每200条写入进度。CSV支持UTF-8/BOM、GB18030/GBK，可手选编码。XLSX使用Android可用的ZIP/SAX解析，不需要Excel、电脑或服务器；支持共享文本、内嵌文本、稀疏单元格、带样式的1900/1904日期、十进制数值、多Sheet选择。真实表头扫描前100行，不假设第一行为表头。

字段按同义词匹配，用户可修改。最低要求时间/金额；MoneyParser增加严格单元格解析方法，既有通知金额逻辑未动。方向未知显示问题，无方向可正负推断并提示；无法解析的日期不替换成当前时间。预览显示文件、来源、各方向数量、重复数量和逐行问题；坏行不阻止其他记录预览，失败原因可在结果后分页查看。

外部分类优先，支持自动名称匹配和手选现有分类/未分类；文件无分类时调用既有分类器（规则、商户、关键词等），保持原优先级，不写学习规则。推断仍未确认，外部映射由本次导入确认。

去重使用规范化商户、金额、方向及秒级时间的SHA256，再结合来源域/方向/外部交易单号的稳定指纹，同时检查库内和文件内重复。不是金额单列去重。默认跳过；选择全部导入时给重复候选生成独立指纹。实际写入前在事务中重新检查。确实同秒同金额同商户的两笔会标为“可能重复”，用户可选择全部导入。

## 11–18. 格式验证情况

| 来源 | 当前状态 |
|---|---|
| 微信官方XLSX | 用户提供文件158笔全部解析，Android真实运行及内存Room写入通过；127支出、18收入、7退款、6中性交易，0问题 |
| 微信CSV | 同字段合成测试通过；无真实CSV样本 |
| 支付宝官方CSV | 用户提供GB18030文件12笔全部解析，Android运行与内存Room写入通过，0问题 |
| 支付宝XLSX | 同字段通用Workbook机制可处理；没有官方真实XLSX样本 |
| 通用XLSX/CSV | 日期、金额、编码、字段映射、共享文本、公式拒绝和坏行处理有测试 |
| 钱迹 | 独立Adapter入口，通用Excel/CSV映射；无真实文件验证 |
| 一木记账 | 独立Adapter入口，通用Excel/CSV映射；无真实文件验证 |
| 随手记 | 独立Adapter入口，通用Excel/CSV映射；无真实文件验证 |
| 鲨鱼记账 | SharkAccountingImportAdapter，通用Excel/CSV映射；无真实文件验证 |

微信原支出即便状态“已全额退款”仍为支出；独立“××-退款”流水才转为退款，避免两次抵减。样本原文不写正式数据库、不进Git、不进入应用APK，仅可选测试APK用本地临时副本。公开资料依据和详细边界见[格式兼容矩阵](IMPORT_FORMAT_COMPATIBILITY.md)。

## 19–22. 测试与APK

- JVM **293项通过，0失败、0跳过**，包含50000行CSV预览及两份提供样本。
- Android instrumentation **31项通过，0失败、0跳过**，Pixel6/Android14 AVD；包含通知既有回归、事务导入、重复跳过/全部导入、分类优先、备份全表恢复、ID重映射、失败回滚、Room10→11和1→11迁移、真实XLSX/CSV解析及5页PNG。
- `assembleDebug`成功；APK在模拟器安装启动成功。UI人工2笔导入成功；再次导入0成功/2跳过；CSV、PNG、SAF备份与合并恢复操作通过；AndroidRuntime无崩溃输出。
- 路径：`D:\autoledger\app\build\outputs\apk\debug\app-debug.apk`。
- 0.6.0 / versionCode7，19,203,239字节。
- SHA256：`D17BE4B6152B159FD0ABE7AD792C4974D9BC876868A1F53BCAC33809B80239A4`。
- [机器可读测试记录](../verification/2026-09-26-portability/results.json)。

## 23–25. Git阶段记录

| 阶段 | 提交 |
|---|---|
| Phase1 数据中心及模型 | 50eadb5 |
| Phase2 CSV导出 | 50d7f90 |
| Phase3 长图与分享 | 0b57982 |
| Phase4 完整备份 | 3e771ac |
| Phase5 原子恢复 | 1aa83a1 |
| Phase6 通用导入 | 0a1024c、00010c3 |
| 来源管线及导入事务测试 | 44795bc、41366f8 |
| Phase7 手机XLSX及真实样本适配 | 78ba0f0 |
| Phase8 其他来源通用回退 | cd44d2c |
| Phase9 最终校准、回归及本文档 | 本报告所在的最终提交；准确HEAD及最终git status见交付回复 |

本轮未改写历史提交。基线为f9c41ba；新增代码、测试和记录均分阶段提交。

## 26–28. 数据库、既有业务和已知限制

仅安全新增Room v11的`restored_settings`表，无破坏性迁移、无清空或删除用户表。**没有修改通知监听、增强识别、自动分类优先级、预算预警算法或现有收支计算逻辑**；新增独立数据交换接口、设置恢复存储和MoneyParser单元格方法。

不支持旧式.xls、密码加密工作簿、未解压的外层账单ZIP、宏或公式计算；支持的微信.xlsx和支付宝.csv无需转换。备份为本地明文ZIP，本轮未实现加密。CSV输入32MB/XLSX解压64MB及行列上限明确报错，不静默截断。

本轮尚未在OPPO真机复测；Android26–28逐页SAF保存代码已提供，但没有对应系统设备交互验证。通知实时捕获的旧问题不在本次导入验收结论之内。钱迹等第三方和银行专用文件仍需真实样本验证。建议下一次真机验收优先检查这两份文件的SAF选择、预览与导入，再测试重复导入。
