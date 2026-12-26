# Minute RSI 1.2

Android M1 Quotex market analysis using the independent OTCharts feed.

## Live stream
- Uses OTCharts /v1/stream over HTTPS Server-Sent Events (SSE), not WebSocket.
- Seed candles are fetched once; subsequent live prices build the current minute candle locally.
- Signals are calculated only after a minute candle closes. A detected minute gap blocks new signals until the user restarts the feed and refreshes seed history.
- The free OTCharts tier does not include live streaming. A compatible plan is required.
- Keep the app open while streaming. Stopping or closing the activity disconnects the stream. No hidden background service is claimed.

## Historical test
- Requests up to 500 candles per page and pages backward with before= when the API plan permits it.
- Requires 710 consecutive closed M1 candles: 60 warm-up bars plus 650 forward-looking decision windows.
- Each decision uses only candles available at that time; the next candle is used only to score the outcome.
- Reports signal count, wins, losses, ties, WAIT count, decisive win rate, maximum drawdown, maximum losing streak, and illustrative net result assuming 80% payout.
- The 80% payout is only a fixed what-if assumption. Actual payouts, entry spread, timing, feed corrections, and execution are not reproduced by candle close-to-close tests.
- The backtest is strategy evaluation, not ML training and not proof of future profitability.

## History access
OTCharts free Quotex access exposes the latest 360 candles and does not allow older paging. Older history requires an eligible Build-or-higher data plan. A free key therefore cannot provide 650 forward test opportunities. The app reports this limitation rather than generating fake results.

## Safety
OTCharts is independent, not an official Quotex API. Never enter a Quotex password or session. The app reads prices only and never places orders.
