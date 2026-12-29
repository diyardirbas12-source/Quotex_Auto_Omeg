package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandleOutcomeMathTest {
    @Test
    fun classifiesTheTargetCandlesOwnOpenToCloseMove() {
        // The previous close is 100, but the next candle opens at 110 and closes
        // at 109: the target one-minute candle is DOWN despite a higher close-to-close.
        assertEquals(-1, CandleOutcomeMath.direction(110.0, 112.0, 108.0, 109.0))
        assertEquals(1, CandleOutcomeMath.direction(109.0, 112.0, 108.0, 111.0))
    }

    @Test
    fun classifiesSmallTargetBodiesAsDraws() {
        assertEquals(0, CandleOutcomeMath.direction(100.0, 105.0, 95.0, 100.2))
    }

    @Test
    fun rejectsInvalidOrNonFiniteTargetOhlc() {
        assertNull(CandleOutcomeMath.direction(100.0, 99.0, 101.0, 102.0))
        assertNull(CandleOutcomeMath.direction(Double.NaN, 110.0, 90.0, 105.0))
    }
}
