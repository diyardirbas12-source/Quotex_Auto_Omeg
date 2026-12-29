package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetDataKeyTest {
    @Test
    fun exactCanonicalAssetIdentityIsRetainedDespiteReadableSanitization() {
        assertEquals(AssetDataKey.of(" eur/usd OTC "), AssetDataKey.of("EUR/USD   OTC"))
        assertNotEquals(AssetDataKey.of("EUR/USD"), AssetDataKey.of("EUR-USD"))
        assertNotEquals(AssetDataKey.of("EUR/USD OTC"), AssetDataKey.of("EUR/USD"))
    }

    @Test
    fun generatedKeysContainReadableAssetAndStableHashSuffix() {
        val key = AssetDataKey.of("EUR/USD OTC")
        assertTrue(key.startsWith("EUR_USD_OTC_"))
        assertTrue(key.length > "EUR_USD_OTC_".length)
    }
}
