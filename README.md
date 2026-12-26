# QUOTEX AUTO Ω — Telegram Bot Signal Monitor

Android app that reads the notification preview of **@EyadTraderBot** and displays the latest parsed signal, a countdown, and an optional floating panel over Quotex.

## Version 1.2.0

- Modern Arabic RTL dashboard with a dark, high-contrast mobile layout.
- Signal card with pair, timeframe, CALL/PUT direction, entry time, payout (when present), and a live countdown.
- Local counters for accepted, ignored, and duplicate messages.
- Clear status indicators for notification access, floating-window permission, and exact alarms.
- Floating signal reminder and a local alert scheduled 5 seconds before entry.
- Continues to use the Android notification listener and local storage; no paid cloud service is required.

## Free-use policy

The app itself is free to use: **no subscription, in-app purchase, advertising SDK, paid API key, or paid AI service** is included in the project. Signal parsing, counters, storage, countdown, and reminder scheduling run on the Android device.

Telegram, the signal bot, internet access, and Quotex are separate third-party services. Their own availability, account requirements, or terms are not changed by this app.

## How signal reception works

This app reads **Android Telegram notifications**, not Telegram's private bot API. It can only process messages that Telegram exposes in a notification preview. In Telegram, open the direct chat with @EyadTraderBot, enable message notifications, and allow full message previews. If notifications are disabled, grouped, or truncated, a message may not be parsed.

The source filter relies on the notification title/chat metadata shown by your Telegram client. Verify the app's Accepted/Ignored counters with a test signal before relying on it. If Telegram labels the chat differently on your device, the bot may be ignored until that metadata is available.

Entry times are interpreted in the Android device's current time zone. The dashboard displays that time-zone ID. Set the phone clock/time zone to the same basis as the bot and Quotex before testing. Exact-alarm permission improves timing; without it Android may deliver a reminder late.

The parser validates common 3-letter currency/asset codes, M1–M5 timeframe, direction, and HH:mm or HH:mm:ss entry time. Unsupported message formats are counted as ignored, not guessed. The app does not calculate an independent market forecast, verify the trading outcome, or guarantee signal accuracy.

## Install and configure

1. Install the APK and allow notification permission.
2. Tap **تفعيل قراءة إشعارات تيليجرام** and enable QUOTEX AUTO Ω in Android's Notification Access settings.
3. In Telegram, open the direct bot chat **@EyadTraderBot**, enable notifications, and set message previews to show the full text.
4. Return to the app and grant floating-window permission.
5. Tap **إظهار اللوحة فوق Quotex**. Keep the foreground-service notification active while using the overlay.
6. Grant Exact alarm access when Android offers it.
7. Send or wait for a test bot signal and confirm the pair, direction, entry time, source status, and countdown before using it with a live account.

## Build

Open the project in Android Studio and run:

```bash
gradle --no-daemon :app:assembleDebug
```

GitHub Actions also builds a debug APK on pushes to `main` and uploads it as an artifact named `QUOTEX-AUTO-Omega-debug-apk`.

Package: `com.quotexauto.omega`  
Version: `1.2.0` (versionCode 3)
