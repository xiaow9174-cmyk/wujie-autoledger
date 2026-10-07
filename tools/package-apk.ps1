<#
  一轮对外交付的打包流程：构建 → 用「版本 + 实际打包时间」唯一命名 → 记录哈希。

  只在**交付新测试包**时跑。日常开发直接 .\gradlew.bat assembleDebug 即可，
  本脚本**不会修改版本文件**（版本由人决定并提交在 app/build.gradle.kts 里）——
  自动递增版本会让「这个 APK 是哪次提交」变得无法追溯。

  用法：
    powershell -ExecutionPolicy Bypass -File tools\package-apk.ps1
    powershell -ExecutionPolicy Bypass -File tools\package-apk.ps1 -SkipBuild   # 用已有产物
#>
param([switch]$SkipBuild)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$apk = Join-Path $root "app\build\outputs\apk\debug\app-debug.apk"
$dist = Join-Path $root "dist"
$aapt = "C:\Android\Sdk\build-tools\34.0.0\aapt.exe"

if (-not $SkipBuild) {
    Push-Location $root
    $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot"
    $env:ANDROID_HOME = "C:\Android\Sdk"
    & .\gradlew.bat assembleDebug --console=plain
    $code = $LASTEXITCODE
    Pop-Location
    if ($code -ne 0) { throw "assembleDebug 失败，未产出交付包" }
}
if (-not (Test-Path $apk)) { throw "找不到构建产物：$apk" }

# 版本从 **APK 本身** 读（aapt），不是脚本里的变量：文件名与包内元数据必须一致，
# 否则会出现「文件名写着 0.6.2、装上去显示 0.6.1」这种最容易被误判的交付问题。
$badging = & $aapt dump badging $apk
$versionName = ([regex]::Match(($badging -join "`n"), "versionName='([^']+)'")).Groups[1].Value
$versionCode = ([regex]::Match(($badging -join "`n"), "versionCode='([^']+)'")).Groups[1].Value
if (-not $versionName -or -not $versionCode) { throw "无法从 APK 读出版本信息" }

New-Item -ItemType Directory -Force -Path $dist | Out-Null
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$name = "误解记账_v${versionName}_${versionCode}_${stamp}.apk"
$target = Join-Path $dist $name
Copy-Item $apk $target -Force

$hash = (Get-FileHash $target -Algorithm SHA256).Hash
$size = (Get-Item $target).Length
$note = @"
APK 名称：$name
版本：$versionName（versionCode $versionCode）
大小：$size 字节
SHA256：$hash
打包时间：$stamp
覆盖安装：adb install -r "$target"
说明：dist/ 不进版本库；本轮的变更与未验证项见 PROJECT_CONTEXT.md 的当前阶段小节。
"@
$notePath = Join-Path $dist "交付说明_$stamp.txt"
$note | Out-File -FilePath $notePath -Encoding utf8
Write-Output $note
