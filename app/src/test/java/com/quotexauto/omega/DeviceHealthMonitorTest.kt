package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceHealthMonitorTest {
    @Test
    fun throttlesWhenHeapOrThermalHeadroomIsLow() {
        val heap = DeviceHealthMonitor.assess(
            heapUsedBytes = 900L * 1024L * 1024L,
            heapMaxBytes = 1024L * 1024L * 1024L,
            availableSystemRamBytes = 2L * 1024L * 1024L * 1024L,
            thermalStatus = 0
        )
        assertTrue(heap.shouldThrottle)
        assertEquals(700L, heap.recommendedFrameIntervalMs)

        val thermal = DeviceHealthMonitor.assess(
            heapUsedBytes = 300L * 1024L * 1024L,
            heapMaxBytes = 1024L * 1024L * 1024L,
            availableSystemRamBytes = 2L * 1024L * 1024L * 1024L,
            thermalStatus = 4
        )
        assertTrue(thermal.shouldThrottle)
    }

    @Test
    fun keepsNormalCaptureCadenceWithHealthyResources() {
        val result = DeviceHealthMonitor.assess(
            heapUsedBytes = 200L * 1024L * 1024L,
            heapMaxBytes = 1024L * 1024L * 1024L,
            availableSystemRamBytes = 2L * 1024L * 1024L * 1024L,
            thermalStatus = 1
        )
        assertEquals(300L, result.recommendedFrameIntervalMs)
        assertTrue(!result.shouldThrottle)
    }
}
