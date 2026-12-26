# Device Test Checklist — QUOTEX AUTO Ω 1.1.0

This checklist is for verifying notification and overlay behavior on a physical Android device.

1. Open the direct Telegram conversation with @EyadTraderBot.
2. Enable Telegram notifications and full message previews.
3. Grant QUOTEX AUTO Ω Notification Access.
4. Grant the app permission to display over other apps.
5. Enable the floating panel and confirm its persistent service notification is visible.
6. Grant exact-alarm access where Android supports it.
7. Confirm the device time and time zone match the time basis used by the bot and Quotex.
8. Send a test signal and verify pair, timeframe, CALL/PUT direction, entry time, optional payout percentage, and countdown.
9. Confirm the reminder sounds and vibrates five seconds before the stated entry time.
10. Send a similar notification from another Telegram chat and confirm it is rejected.
11. Confirm duplicate notifications do not schedule duplicate reminders.
12. Verify that no Quotex account login or order execution occurs.

Do not evaluate parser reliability using a live-money trade. Telegram notification previews and Android battery restrictions can affect delivery, so test while using a demo account.
