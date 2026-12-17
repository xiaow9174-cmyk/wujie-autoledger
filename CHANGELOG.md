# Changelog

All notable changes to **AutoLedger (误解记账)** are documented in this file.

## [Unreleased]

### Added
- MIT open-source license (`LICENSE`).
- Bilingual documentation (`README.md` in English and `README_zh-CN.md` in Simplified Chinese).
- Contribution guidelines (`CONTRIBUTING.md`), changelog (`CHANGELOG.md`), and GitHub Issue / PR templates.
- GitHub Actions CI workflow for automated Android unit tests (`testDebugUnitTest`).

## [0.6.9] - 2026-10-18

### Improved
- Improved unlabelled merchant name extraction on Alipay payment completion screens.
- Improved actual-paid amount extraction on payment confirmation pages, reducing interference from original/discounted prices.
- Added order-detail merchant enrichment for supported food/order pages to supplement existing expenses without creating duplicate entries.
- Strengthened amount, timestamp, and channel correlation to avoid cross-matching same-amount transactions.
- Kept unknown merchant fields empty instead of displaying placeholder prompts.
- Reduced irrelevant non-transaction noise in debug logs while preserving parsing and enrichment diagnostics.

## [0.6.5] - 2026-10-07

### Added
- Initial public open-source release of AutoLedger.
- Local-only Android automatic bookkeeping via `NotificationListenerService` and optional read-only `AccessibilityService` enrichment for WeChat Pay and Alipay.
- Pending transaction review queue, category suggestions with user-confirmed learning, budgets, statistics, Excel/CSV bill import, and local backup/restore.
