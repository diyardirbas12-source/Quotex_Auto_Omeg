package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenExclusionRegionTest {
    @Test
    fun normalizedRegionMapsToScaledCaptureResolution() {
        val region = NormalizedScreenRegion.fromScreenBounds(
            left = 600,
            top = 40,
            right = 800,
            bottom = 240,
            screenWidth = 800,
            screenHeight = 1_000
        ) ?: error("Expected a visible overlay rectangle")

        assertEquals(PixelScreenBounds(600, 40, 800, 240), region.toPixelBounds(800, 1_000))
        assertEquals(PixelScreenBounds(300, 20, 400, 120), region.toPixelBounds(400, 500))
    }

    @Test
    fun screenBoundsAreClippedAtDisplayEdges() {
        val region = NormalizedScreenRegion.fromScreenBounds(
            left = -20,
            top = -10,
            right = 50,
            bottom = 150,
            screenWidth = 100,
            screenHeight = 100
        ) ?: error("Expected clipped non-empty rectangle")

        assertEquals(PixelScreenBounds(0, 0, 50, 100), region.toPixelBounds(100, 100))
    }

    @Test
    fun emptyOrOffscreenBoundsDoNotCreateAMask() {
        assertNull(
            NormalizedScreenRegion.fromScreenBounds(
                left = 100, top = 20, right = 90, bottom = 40,
                screenWidth = 100, screenHeight = 100
            )
        )
        assertNull(
            NormalizedScreenRegion.fromScreenBounds(
                left = 0, top = 0, right = 1, bottom = 1,
                screenWidth = 0, screenHeight = 100
            )
        )
    }

    @Test
    fun invalidNormalizedFractionsAreRejected() {
        val rejected = runCatching {
            NormalizedScreenRegion(0.8, 0.1, 0.7, 0.5)
        }.isFailure
        assertTrue(rejected)
    }
}
