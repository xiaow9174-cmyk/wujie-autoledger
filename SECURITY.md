# 安全与隐私

## 报告安全问题

请不要在公开 Issue 中粘贴真实通知、支付详情、调试日志、手机号、交易单号或密钥。发现安全问题时，优先通过 GitHub Security Advisory 的私密报告入口联系维护者。

## 本地配置与密钥

本项目当前不依赖云端 API，也不需要 API Key。Android SDK 路径保存在未提交的 `local.properties` 中。将来若增加外部服务或应用签名，密钥必须保存在本机环境变量、未提交的配置文件或 GitHub Actions Secrets 中，代码只读取配置名称，不写入真实值。

`.gitignore` 已排除常见的 `.env`、keystore、私钥、服务账号和签名配置文件。提交前仍应运行：

```powershell
powershell -ExecutionPolicy Bypass -File tools/scan-secrets.ps1 -IncludeHistory
```

扫描器只报告规则名和文件位置，不输出命中的秘密内容。

## 测试数据与调试日志

`samples/` 只允许提交经过脱敏的解析样本。姓名、手机号、账号、订单号、设备标识等应替换为明确的测试占位值，且说明文字中也不得保留原值。

从真机导出的调试日志可能包含通知正文和交易标识，必须留在本机，不得提交。仓库已忽略 `docs/verification/**/exported-log*.txt`。截图在提交前应确认画面无个人信息，并清除 EXIF、文本注释等元数据。

如果秘密曾经进入 Git 历史，仅删除当前文件并不能消除泄露。应先撤销或轮换该秘密，再清理历史；对外发布时使用经过扫描的独立公开仓库。
