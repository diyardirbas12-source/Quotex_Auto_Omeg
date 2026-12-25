package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class TrainingSourcePolicyTest {
    @Test public void acceptsAutomaticAndUserConfirmedOutcomes() {
        assertTrue(TrainingSourcePolicy.isEligibleForTraining("manual"));
        assertTrue(TrainingSourcePolicy.isEligibleForTraining("auto"));
    }

    @Test public void rejectsWeakOrUnknownVisualSources() {
        assertFalse(TrainingSourcePolicy.isEligibleForTraining("visual"));
        assertFalse(TrainingSourcePolicy.isEligibleForTraining("visual_auto"));
        assertFalse(TrainingSourcePolicy.isEligibleForTraining(null));
    }
}
