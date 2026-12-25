package com.diyar.lens;

/** Pure timing helpers shared by the monitor and unit tests. */
final class CycleClock {
    private CycleClock() {}

    static long cycleMillis(int seconds) {
        return Math.max(5L, Math.min(300L, seconds)) * 1000L;
    }

    static long nextBoundary(long deviceTimeMillis, int seconds, int offsetMillis) {
        long adjusted = deviceTimeMillis + offsetMillis;
        long cycle = cycleMillis(seconds);
        return (Math.floorDiv(adjusted, cycle) + 1L) * cycle;
    }

    static long remainingMillis(long deviceTimeMillis, int seconds, int offsetMillis) {
        return nextBoundary(deviceTimeMillis, seconds, offsetMillis)
            - (deviceTimeMillis + offsetMillis);
    }

    /** True only while still before the next candle boundary and inside its lead window. */
    static boolean isPreAlertDue(long adjustedNow,long boundary,long leadMillis) {
        long remaining=boundary-adjustedNow;
        return leadMillis>0 && remaining>0 && remaining<=leadMillis;
    }

    /**
     * Call this at the exact visible candle-close instant. It aligns the
     * nearest epoch-based boundary to the observed close. It cannot discover
     * a broker clock offset on its own.
     */
    static int offsetForObservedBoundary(long deviceTimeMillis, int seconds) {
        long cycle = cycleMillis(seconds);
        long remainder = Math.floorMod(deviceTimeMillis, cycle);
        long delta = remainder <= cycle / 2L ? -remainder : cycle - remainder;
        if (delta < -120000L || delta > 120000L) {
            throw new IllegalArgumentException("The selected cycle requires an offset outside the supported range.");
        }
        return (int) delta;
    }
}
