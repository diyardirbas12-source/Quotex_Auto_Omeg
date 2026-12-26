# QUOTEX AUTO Ω — Telegram Bot Signal Monitor

Android notification reader and floating signal reminder for Quotex. The configured source is **@EyadTraderBot** only.

## Included in version 1.1.0

- Reads Telegram notification previews after Android Notification Access is enabled.
- Accepts notifications whose Telegram source metadata contains the exact bot name **EyadTraderBot**; notifications from other chats/channels are ignored.
- Parses supported forex pairs, OTC suffixes, timeframe (M1–M5), CALL/PUT (also UP/DOWN), and the entry time.
- Stores the latest accepted signal and local counters for accepted, ignored, and duplicate notifications.
- Shows a floating panel over other apps with pair, timeframe, direction, entry time, and live countdown.
- Uses an Android foreground service while the floating panel is enabled.
- Schedules a local sound/vibration reminder **5 seconds before entry**.
- Does not log in to Quotex, access account credentials, or place trades.

## Important limits

This app reads **Android Telegram notifications**, not Telegram's private bot API. It can only process messages that Telegram actually exposes in a notification preview. In Telegram, open the direct chat with @EyadTraderBot, enable message notifications, and allow full message previews. If notifications are disabled, grouped, or truncated, a message may not be parsed.

The source filter relies on the notification title/chat metadata shown by your Telegram client. Verify the app's Accepted/Ignored counters with a test signal before relying on it. If Telegram labels the chat differently on your device, the bot may be ignored until that metadata is available.

Entry times are interpreted in the Android device's current time zone. The dashboard displays that time-zone ID. Set the phone clock/time zone to the same basis as the bot and Quotex before testing. A mismatch can produce an incorrect reminder time. Exact-alarm permission improves timing; without it Android may deliver a reminder late.

The parser validates common 3-letter currency/asset codes, M1–M5 timeframe, direction, and HH:mm or HH:mm:ss entry time. Unsupported message formats are counted as ignored, not guessed. The app does not calculate an independent market forecast or guarantee signal accuracy.

## Install and configure

1. Install the APK and allow notification permission.
2. Tap **Enable Telegram notification access** and enable QUOTEX AUTO Ω in Android's Notification Access settings.
3. In Telegram, open the direct bot chat **@EyadTraderBot**, enable notifications, and set message previews to show the full text.
4. Return to the app and grant **floating window permission**.
5. Tap **Show floating panel over Quotex**. Keep the foreground-service notification active while using the overlay.
6. Grant **Exact alarm** access when Android offers it.
7. Send or wait for a test bot signal and confirm the pair, direction, entry time, source status, and countdown before using it with a live account.

## Build

Open the project in Android Studio and run gradle --no-daemon :app:assembleDebug.

GitHub Actions also builds a debug APK on pushes to main and uploads it as an artifact named QUOTEX-AUTO-Omega-debug-apk.

Package: com.quotexauto.omega  
Version: 1.1.0 (versionCode 2)
