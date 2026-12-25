package com.diyar.lens;

/** Defines which completed outcome sources may enter the live screen model. */
final class TrainingSourcePolicy {
    private TrainingSourcePolicy() {}

    /**
     * Automatic outcomes are inferred from a stable, high-quality closed-looking
     * chart region and remain visual estimates, not broker-verified OHLC.
     * Weak historical pseudo-labels are deliberately excluded.
     */
    static boolean isEligibleForTraining(String source) {
        return "manual".equals(source) || "auto".equals(source);
    }
}
