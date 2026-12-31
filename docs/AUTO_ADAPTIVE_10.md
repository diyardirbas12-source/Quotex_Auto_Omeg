# AUTO ADAPTIVE 10 — Q-ENGINE PRO MAX

The AUTO path is restricted to ten independent strategies. The existing wider catalogue remains available for manual selection and is not searched by AUTO.

| ID | Strategy | Market condition |
|---|---|---|
| MOVING_AVERAGE | EMA Pullback | Directional trend |
| SUPERTREND | Supertrend | Directional trend / strong momentum |
| ALLIGATOR | Alligator | Mature directional trend |
| MACD_HISTOGRAM | MACD Histogram | Strong momentum |
| BOLLINGER | Bollinger Bands Reversal | Range |
| R01 | RSI Mean Reversion | Range |
| R07 | Support & Resistance Rejection | Range |
| B02 | Bollinger Squeeze | Compression / confirmed breakout |
| B07 | Donchian Breakout | Confirmed breakout |
| V06 | False Breakout / Liquidity Sweep | Failed breakout |

## Routing rules

- The market classifier uses completed M1 candles only.
- It classifies uptrend, downtrend, range, strong momentum, weak volatility, compression, true breakout, false breakout, abnormal volatility, transitional market, or insufficient history.
- Abnormal volatility, weak volatility, transitional conditions, and insufficient history do not force a trade.
- AUTO builds a shortlist only from the strategies mapped to the current regime. It ranks eligible setups using the active pair's observed, resolved paper outcomes and current setup quality, then selects one strategy.
- The selected strategy is locked for the source M1 interval. A direction is locked separately by the existing minute signal latch.
- Each strategy retains its own setup rules and indicator calculations; no direction voting or indicator blending is used.
- Performance evidence remains isolated by strategy, pair, and market regime. A score of 0–100 is a technical setup score, not a win probability.

## Validation

The Android workflow runs unit tests, assembles the APK, runs lint, and uploads the debug APK as a workflow artifact. Paper results must be checked on the actual Quotex chart before any live use; the project does not guarantee a win rate.
