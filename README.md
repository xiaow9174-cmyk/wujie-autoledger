> **English** | [简体中文](README_zh-CN.md)

# AutoLedger (误解记账)

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android CI](https://github.com/xiaow9174-cmyk/wujie-autoledger/actions/workflows/ci.yml/badge.svg)](https://github.com/xiaow9174-cmyk/wujie-autoledger/actions/workflows/ci.yml)
[![Secret Scan](https://github.com/xiaow9174-cmyk/wujie-autoledger/actions/workflows/secret-scan.yml/badge.svg)](https://github.com/xiaow9174-cmyk/wujie-autoledger/actions/workflows/secret-scan.yml)
[![Latest Release](https://img.shields.io/github/v/release/xiaow9174-cmyk/wujie-autoledger)](https://github.com/xiaow9174-cmyk/wujie-autoledger/releases/latest)

**A local-first, privacy-focused Android automatic bookkeeping app.**

AutoLedger captures WeChat Pay and Alipay transactions using official Android system APIs—`NotificationListenerService` and optional read-only `AccessibilityService`—with **zero network permissions**, **no cloud sync**, and **no hooks or root access**. All financial data stays strictly on your device.

[Download Latest APK](https://github.com/xiaow9174-cmyk/wujie-autoledger/releases/latest) · [Report an Issue](https://github.com/xiaow9174-cmyk/wujie-autoledger/issues) · [Changelog](CHANGELOG.md)

## System Requirements

- **Supported**: Android 8.0 (API 26) and above.
- **Not supported**: Huawei HarmonyOS 4.0 and above.

## Features

| Feature | Description |
|---|---|
| Automatic Capture | Parses user-authorized WeChat Pay and Alipay payment notifications into local transactions |
| Read-Only Page Enrichment | Optionally reads supported payment and order-detail screens to fill in actual paid amount, merchant, or counterparty |
| Pending Review Queue | Holds incomplete or ambiguous records for user verification instead of silently writing inaccurate entries |
| Category Suggestions & Learning | Suggests categories using merchant names, rules, and historical user confirmations—clearly distinguishing inferred vs. confirmed categories |
| Ledger & Statistics | Daily/monthly transaction views, manual editing, spending summaries, and category breakdowns |
| Budget Alerts | Monthly budget tracking with configurable warning thresholds |
| Bill Import | Imports WeChat Pay, Alipay, and generic CSV / Excel statements |
| Local Backup & Export | Offline backup, restore, export, and shareable bill summary cards |
| Diagnostics | Exportable local debug logs for troubleshooting parsing edge cases |

## How It Works

AutoLedger combines two official, user-authorized signal paths:

1. **Payment Notifications (`NotificationListenerService`)**: Extracts transaction amount, direction (expense/income), channel, and timestamp from allowlisted payment notifications.
2. **Read-Only Page Enrichment (`AccessibilityService`, optional)**: Reads visible text nodes on supported payment confirmation and order-detail screens to enrich merchant names and actual paid amounts, correlating them with recent transactions by amount, channel, and time window.

Order pages only enrich existing expenses and never create standalone expenses on their own. When a merchant name is unavailable, the field remains empty rather than guessing.

## Privacy & Security Guarantees

- **100% On-Device**: Notifications, ledger entries, rules, and backups remain on the device.
- **No Network Permission**: The APK does not request `INTERNET` and never uploads user data.
- **No Account Required**: Ready to use immediately without sign-up or login.
- **Read-Only & Non-Invasive**: The optional accessibility service only reads screen text—it never performs clicks, gestures, screenshots, hooking, or private database access.

See [SECURITY.md](SECURITY.md) for the security policy and secret-scanning workflow.

## Tech Stack

- **Language**: Kotlin 2.0 (with `BigDecimal` for all monetary calculations)
- **UI**: Jetpack Compose + Material 3 + Navigation Compose
- **Storage**: Room Database (with exported schema & migration tests) + DataStore Preferences
- **Testing**: JUnit 4 unit tests (JVM) + Room migration & instrumentation tests

## Installation

1. Download the `.apk` file from **Assets** on the [Releases](https://github.com/xiaow9174-cmyk/wujie-autoledger/releases) page (do not download `Source code` archives for installation).
2. Install and open AutoLedger, then grant **Notification Access** as prompted.
3. Optionally grant **Read-Only Accessibility Service** to enable merchant/order enrichment.
4. Make a payment and review the captured transaction or pending item in the Ledger tab.

> Note: Current release APKs are signed with a debug certificate. Back up your ledger under **Settings → Data & Backup** before upgrading.

## Building & Testing Locally

Requires **JDK 17** and **Android SDK** (`compileSdk 34`):

```bash
# Run JVM unit tests
./gradlew testDebugUnitTest

# Build debug APK (output: app/build/outputs/apk/debug/app-debug.apk)
./gradlew assembleDebug
```

Before publishing or opening a PR, run the secret scanner:

```powershell
powershell -ExecutionPolicy Bypass -File tools/scan-secrets.ps1 -IncludeHistory
```

## Contributing & License

- Contributions, parser adaptations, and bug reports are welcome! Please read [CONTRIBUTING.md](CONTRIBUTING.md) before submitting a PR.
- Licensed under the [MIT License](LICENSE).
