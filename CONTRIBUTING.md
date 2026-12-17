# Contributing to AutoLedger

Thank you for your interest in contributing to **AutoLedger (误解记账)**!

## Core Principles

All contributions must preserve AutoLedger's privacy and safety guarantees:

1. **Local-only data**: Do not introduce network permissions, telemetry, analytics, or cloud uploads.
2. **Official Android APIs only**: Never use hooks, private database access, simulated clicks, gestures, or screenshots.
3. **No silent wrong data**: Automatic categories are suggestions until confirmed by the user. Uncertain transactions should go to the pending queue rather than silently writing inaccurate entries.
4. **Sanitized samples only**: Never commit real personal payment notifications, order IDs, phone numbers, or exported device logs.

## Development Setup

- **JDK**: 17
- **Android SDK**: `compileSdk 34`, `minSdk 26`
- **Build tool**: Gradle Wrapper (`./gradlew` or `.\gradlew.bat`)

Run unit tests locally:

```bash
./gradlew testDebugUnitTest
```

Build the debug APK:

```bash
./gradlew assembleDebug
```

## Before Opening a Pull Request

1. Ensure `./gradlew testDebugUnitTest` passes.
2. Add or update unit tests for parser, merchant extraction, repository, or rule changes.
3. Run the secret scanner to verify no credentials or sensitive logs are included:

   ```powershell
   powershell -ExecutionPolicy Bypass -File tools/scan-secrets.ps1
   ```

4. Follow [Conventional Commits](https://www.conventionalcommits.org/) (`feat:`, `fix:`, `docs:`, `refactor:`, `test:`, `chore:`).
5. Keep source files UTF-8 without BOM (except PowerShell scripts under `tools/`, which require UTF-8 with BOM for Windows PowerShell 5.1 compatibility).

## Reporting Parsing Issues

When reporting a missed or misparsed payment notification/page:

- Include app version, Android version, device model, and payment channel (WeChat Pay / Alipay).
- Provide **redacted** text samples or sanitized debug logs (mask names, phone numbers, account IDs, and order numbers).
- Describe both the expected result and the actual result.

## License

By contributing, you agree that your contributions will be licensed under the [MIT License](LICENSE).
