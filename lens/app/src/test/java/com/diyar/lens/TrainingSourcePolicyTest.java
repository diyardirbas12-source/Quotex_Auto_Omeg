package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class TrainingSourcePolicyTest {
    @Test public void acceptsOnlyUserConfirmedLabels() {
        assertTrue(TrainingSourcePolicy.isEligibleForTraining("manual"));
        assertFalse(TrainingSourcePolicy.isEligibleForTraining("auto"));
        assertFalse(TrainingSourcePolicy.isEligibleForTraining("visual"));
        assertFalse(TrainingSourcePolicy.isEligibleForTraining("visual_auto"));
        assertFalse(TrainingSourcePolicy.isEligibleForTraining(null));
    }
}
