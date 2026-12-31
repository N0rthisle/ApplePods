package io.github.n0rthisle.applepods.keepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepHeartRateStateTest {
    @Test
    fun validStreamingSampleIsActiveUntilTimeout() {
        val state = KeepHeartRateState()
        state.update(true, true, 76, 1_000L)

        assertTrue(state.isActive(1_000L))
        assertTrue(state.isAdvertising(1_000L))
        assertEquals(76, state.getBpm(1_000L))
        assertTrue(state.isActive(1_000L + KeepHeartRateState.STALE_AFTER_MILLIS))
        assertTrue(state.isAdvertising(1_000L + KeepHeartRateState.STALE_AFTER_MILLIS))
        assertFalse(state.isActive(1_001L + KeepHeartRateState.STALE_AFTER_MILLIS))
        assertFalse(state.isAdvertising(1_001L + KeepHeartRateState.STALE_AFTER_MILLIS))
        assertEquals(-1, state.getBpm(1_001L + KeepHeartRateState.STALE_AFTER_MILLIS))
    }

    @Test
    fun disabledStoppedAndInvalidSamplesAreRejected() {
        val state = KeepHeartRateState()

        state.update(false, true, 76, 1_000L)
        assertFalse(state.isActive(1_000L))
        assertFalse(state.isAdvertising(1_000L))

        state.update(true, false, 76, 1_000L)
        assertFalse(state.isActive(1_000L))
        assertTrue(state.isAdvertising(1_000L))

        state.update(true, true, 29, 1_000L)
        assertFalse(state.isActive(1_000L))
        assertFalse(state.isAdvertising(1_000L))

        state.update(true, true, 221, 1_000L)
        assertFalse(state.isActive(1_000L))
        assertFalse(state.isAdvertising(1_000L))
    }

    @Test
    fun enabledWarmupAdvertisesUntilWarmupTimeout() {
        val state = KeepHeartRateState()
        state.update(true, false, -1, 5_000L, "AirPods Pro 3", 84)

        assertFalse(state.isActive(5_000L))
        assertTrue(state.isAdvertising(5_000L))
        assertTrue(state.isAdvertising(5_000L + KeepHeartRateState.WARMUP_STALE_AFTER_MILLIS))
        assertFalse(state.isAdvertising(5_001L + KeepHeartRateState.WARMUP_STALE_AFTER_MILLIS))
        assertEquals("AirPods Pro 3", state.deviceName)
        assertEquals(84, state.batteryLevel)
    }

    @Test
    fun blankDeviceNameAndOutOfRangeBatteryFallbackSafely() {
        val state = KeepHeartRateState()
        state.update(true, true, 128, 2_000L, "   ", 150)

        assertEquals(VirtualHeartRateBleSpec.DEFAULT_DEVICE_NAME, state.deviceName)
        assertEquals(-1, state.batteryLevel)
        assertEquals(128, state.getBpm(2_000L))
    }
}
