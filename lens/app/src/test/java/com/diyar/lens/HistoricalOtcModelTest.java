package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class HistoricalOtcModelTest {
    @Test public void reproducesTheEmbeddedHistoricalSandboxEstimate() {
        assertEquals(0.5312690063591413, HistoricalOtcModel.probabilityUp(), 1e-12);
        assertEquals("UP", HistoricalOtcModel.direction());
    }

    @Test public void failedHoldoutNeverQualifiesAsALiveModel() {
        assertFalse(HistoricalOtcModel.passedIndependentTest());
        assertTrue(HistoricalOtcModel.TEST_ACCURACY < HistoricalOtcModel.TEST_BASELINE);
        assertTrue(HistoricalOtcModel.TEST_BRIER > 0.25);
        assertEquals(3244, HistoricalOtcModel.TRAINING_LABELS);
        assertEquals(479, HistoricalOtcModel.TEST_LABELS);
    }
}
