# 导入兼容依据（2026-09-26）

正式入口：设置 → 数据与备份 → 导入账单。解析、预览、映射和数据库写入全部在 Android 本机完成；AI 和电脑不参与实际用户流程。

| 来源 | 文件 | 依据与验证 | 支持边界 |
|---|---|---|---|
| 微信 | XLSX | 用户提供的官方格式文件，158笔；JVM和Android解析及内存Room重复导入测试 | 原支出与独立退款分别保留；中性交易不计收支 |
| 微信 | CSV | 同字段合成测试 | 未提供真实CSV文件 |
| 支付宝 | CSV | 用户提供GB18030文件12笔；JVM和Android解析/内存Room写入 | 自动编码、表头前说明、交易单号制表符 |
| 支付宝 | XLSX | OOXML解析器和同字段Adapter组合 | 尚无官方真实XLSX样本 |
| 通用 | XLSX / CSV | 合成测试：共享文本、内嵌文本、稀疏单元格、1900/1904日期、映射、错误行 | 必须有时间、金额；方向可映射或显式指定；不执行公式 |
| 钱迹 / 一木 / 随手记 / 鲨鱼 | XLSX / CSV | 已提供独立Adapter入口和通用字段映射 | 未取得各家真实导出文件；不宣称专用格式已验证 |
| 银行 | 可映射的XLSX / CSV | 通用引擎 | 没有专用银行格式承诺 |

## 公开资料核对

- [钱迹官方导出指南](https://docs.qianjiapp.com/export_guide.html)确认提供Excel/CSV和JSON导出，但本次未取得可靠的完整当前列定义。
- [一木官网](https://yimubill.com/)未给出本次可验证的完整文件规范。
- [随手记](https://www.sui.com/trial.do)的公开页面不足以确认所有模板导出列与收支语义。
- [鲨鱼官网](https://www.shayujizhang.com/)说明可导出Excel，未给出完整列规范。
- XLSX实现参考[Microsoft SpreadsheetML文档](https://learn.microsoft.com/en-us/office/open-xml/spreadsheet/overview)与[日期系统说明](https://support.microsoft.com/en-us/excel/change-the-date-system-format-or-two-digit-year-interpretation)，独立编写，不复制第三方实现。

## 文件边界

支持未加密.xlsx、UTF-8/UTF-8 BOM/GB18030（包含GBK）CSV。旧式.xls、密码加密Excel、账单外层ZIP、宏文件、公式计算不支持；界面明确报错。用户给出的微信.xlsx本身已解压，可直接选择，无须转换。

最多100000条CSV记录、128列、单元格64000字符；CSV输入32MB；XLSX解压总量64MB、最多30个可见Sheet。多个Sheet自动优先选择有时间/金额表头的账单表，仍可手选。超限明确提示，不截断后假装完整。

样本原文不提交Git、不随正式APK发布。可选样本测试使用`-PbillSampleDir`指向开发者自行提供的文件夹，Android测试副本仅在`app/build/generated/bill-fixtures`；运行依赖均为本地，代码不上传任何账单。
