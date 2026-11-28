# QUOTEX AUTO Ω

Android app for parsing Quotex-style signals from Telegram notifications and issuing a local reminder 10 seconds before entry.

## Scope
- Reads Telegram notifications after the user enables Android Notification Access.
- Parses pair, timeframe, entry time, and CALL/PUT direction.
- Schedules a local reminder 10 seconds before entry.
- Stores the latest signal locally.
- Default reference stake: USD 1 (display only).

## Limitations
This app does NOT log in to Quotex, place trades, manage accounts, or execute orders. Telegram may truncate notification text; parsing depends on the bot message format and notification preview. Confirm timezone and test thoroughly. Android notification/exact-alarm settings and battery restrictions may affect reminders.

## Build
Open in Android Studio and build app:assembleDebug. GitHub Actions builds a debug APK on pushes to main or manual dispatch; download it from the workflow run's Artifacts section.

## Setup
1. Install the debug APK.
2. Grant notification permission.
3. Tap Enable Telegram access and enable QUOTEX AUTO Ω in Android Notification Access settings.
4. Ensure Telegram displays full signal previews.
5. Test using non-live/demo signals.

Package: com.quotexauto.omega
