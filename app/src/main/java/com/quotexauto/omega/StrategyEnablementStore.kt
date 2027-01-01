package com.quotexauto.omega

import android.content.Context

/**
 * Local strategy enablement. All 105 engines start enabled; disabling one engine
 * never changes the definitions or parameters of the other engines.
 */
object StrategyEnablementStore {
    private const val PREFS = "q_engine_strategy_enablement_25"
    private const val KEY_DISABLED = "disabled_ids"

    @Volatile
    private var activeEnabledIds: Set<String>? = null

    fun refresh(context: Context): Set<String> {
        val disabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_DISABLED, emptySet())
            .orEmpty()
        val known = AtlasStrategyCatalogue.all().map { it.id }.toSet()
        return (known - disabled).also { activeEnabledIds = it }
    }

    fun enabledIds(context: Context): Set<String> = refresh(context)

    fun setEnabled(context: Context, id: String, enabled: Boolean) {
        val knownId = AtlasStrategyCatalogue.find(id)?.id ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val disabled = prefs.getStringSet(KEY_DISABLED, emptySet())
            .orEmpty().toMutableSet()
        if (enabled) disabled.remove(knownId) else disabled.add(knownId)
        AtlasAutoStrategySelector.reset()
        prefs.edit().putStringSet(KEY_DISABLED, disabled).apply()
        refresh(context)
    }

    fun isEnabled(id: String): Boolean {
        val current = activeEnabledIds
        return current == null || id in current
    }

    fun enabledCount(context: Context): Int = enabledIds(context).size
}
