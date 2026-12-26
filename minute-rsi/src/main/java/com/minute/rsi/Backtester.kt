package com.minute.rsi

data class BacktestReport(
    val opportunities: Int,
    val signals: Int,
    val wins: Int,
    val losses: Int,
    val ties: Int,
    val waits: Int,
    val winRate: Double?,
    val netAt80Payout: Double,
    val maxDrawdown: Double,
    val maxLosingStreak: Int,
    val firstTime: Long,
    val lastTime: Long
)

/**
 * Chronological one-candle-forward test. Each decision uses bars up to index i only;
 * the next candle is read only to score the outcome. This is not model training.
 */
object Backtester {
    const val MIN_OPPORTUNITIES = 650
    private const val WARMUP_BARS = 60

    fun evaluate(candles: List<Candle>, marketOpen: Boolean? = true): BacktestReport {
        require(candles.size >= WARMUP_BARS + MIN_OPPORTUNITIES) {
            "يلزم 710 شمعة متصلة على الأقل لاختبار 650 فرصة."
        }
        val bars = candles.sortedBy { it.time }
        require(bars.zipWithNext().all { (a, b) -> b.time - a.time == 60L }) {
            "لا يمكن الاختبار: توجد فجوات زمنية في سجل الشموع."
        }

        val startIndex = bars.size - MIN_OPPORTUNITIES - 1
        var signals = 0
        var wins = 0
        var losses = 0
        var ties = 0
        var waits = 0
        var equity = 0.0
        var peak = 0.0
        var maxDrawdown = 0.0
        var losingStreak = 0
        var maxLosingStreak = 0

        for (i in startIndex until bars.lastIndex) {
            val history = bars.subList(0, i + 1)
            val current = bars[i]
            val next = bars[i + 1]
            val result = MarketAnalyzer.analyze(history, current.time + 60L, marketOpen)

            when (result.direction) {
                "UP" -> {
                    signals++
                    when {
                        next.close > current.close -> {
                            wins++
                            equity += 0.80
                            losingStreak = 0
                        }
                        next.close < current.close -> {
                            losses++
                            equity -= 1.0
                            losingStreak++
                            maxLosingStreak = maxOf(maxLosingStreak, losingStreak)
                        }
                        else -> {
                            ties++
                            losingStreak = 0
                        }
                    }
                }
                "DOWN" -> {
                    signals++
                    when {
                        next.close < current.close -> {
                            wins++
                            equity += 0.80
                            losingStreak = 0
                        }
                        next.close > current.close -> {
                            losses++
                            equity -= 1.0
                            losingStreak++
                            maxLosingStreak = maxOf(maxLosingStreak, losingStreak)
                        }
                        else -> {
                            ties++
                            losingStreak = 0
                        }
                    }
                }
                else -> waits++
            }
            peak = maxOf(peak, equity)
            maxDrawdown = maxOf(maxDrawdown, peak - equity)
        }

        val decisive = wins + losses
        return BacktestReport(
            opportunities = MIN_OPPORTUNITIES,
            signals = signals,
            wins = wins,
            losses = losses,
            ties = ties,
            waits = waits,
            winRate = if (decisive > 0) wins.toDouble() / decisive.toDouble() else null,
            netAt80Payout = equity,
            maxDrawdown = maxDrawdown,
            maxLosingStreak = maxLosingStreak,
            firstTime = bars[startIndex].time,
            lastTime = bars.last().time + 60L
        )
    }
}
