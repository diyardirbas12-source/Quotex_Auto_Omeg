package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class CandleModelValidationTest {
    @Test public void qualifiesOnlyWhenTestBeatsBaselineWithWilsonMargin() {
        assertTrue(CandleModel.passesHoldout(1000, 620, 500, 500, 0.22));
        assertFalse(CandleModel.passesHoldout(1000, 520, 520, 480, 0.24));
        assertFalse(CandleModel.passesHoldout(1000, 530, 520, 480, 0.20));
    }

    @Test public void rejectsSmallImbalancedOrPoorlyCalibratedHoldouts() {
        assertFalse(CandleModel.passesHoldout(99, 90, 50, 49, 0.10));
        assertFalse(CandleModel.passesHoldout(500, 300, 450, 50, 0.10));
        assertFalse(CandleModel.passesHoldout(500, 350, 250, 250, 0.25));
        assertFalse(CandleModel.passesHoldout(500, 350, 250, 250, Double.NaN));
    }

    @Test public void wilsonLowerBoundIsConservative() {
        double lower = CandleModel.wilsonLowerBound(530, 1000);
        assertTrue(lower < 0.53);
        assertTrue(lower > 0.49);
        assertEquals(0.0, CandleModel.wilsonLowerBound(0, 0), 0.0);
    }
}
