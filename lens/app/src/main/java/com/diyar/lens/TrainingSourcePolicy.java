package com.diyar.lens;

/** Defines which outcome provenance is allowed to train the live screen model. */
final class TrainingSourcePolicy {
    private TrainingSourcePolicy() {}

    /** Screen-pixel estimates are useful for audit, but only user-confirmed labels train. */
    static boolean isEligibleForTraining(String source) {
        return "manual".equals(source);
    }
}
