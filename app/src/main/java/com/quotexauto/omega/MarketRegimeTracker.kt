package com.quotexauto.omega

data class MarketRegimeTransition(
    val current: String,
    val previous: String?,
    val changed: Boolean,
    val changeCount: Int
) {
    val displayLabel: String
        get() = if (changed && previous != null) "$current (تغير من $previous)" else current
}

/** Session-local regime transition detector; independent of signal direction. */
class MarketRegimeTracker {
    private var previous: String? = null
    private var changes = 0

    @Synchronized
    fun observe(regime: String): MarketRegimeTransition {
        val normalized = regime.trim().ifBlank { "غير محدد" }
        val old = previous
        val changed = old != null && old != normalized
        if (changed) changes++
        previous = normalized
        return MarketRegimeTransition(normalized, old, changed, changes)
    }

    @Synchronized
    fun reset() {
        previous = null
        changes = 0
    }
}
