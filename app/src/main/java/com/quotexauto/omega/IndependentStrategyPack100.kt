package com.quotexauto.omega

/**
 * Public facade for the 100-engine catalogue. The rule implementations live
 * beside the original engine math so each entry has its own closed-candle rule.
 */
object IndependentStrategyCatalogue {
    const val ENGINE_COUNT = 100

    fun all(): List<StandaloneM1Strategy> = IndependentStrategyPack100.engines

    fun count(): Int = IndependentStrategyPack100.count()

    fun names(): List<String> = IndependentStrategyPack100.names()

    fun byId(id: String): StandaloneM1Strategy? =
        IndependentStrategyPack100.engines.firstOrNull { it.id == id }

    fun byName(name: String): StandaloneM1Strategy? =
        IndependentStrategyPack100.engineByName(name)
}
