package io.github.n0rthisle.applepods.keepbridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepHeartRateLeaseControllerTest {
    @Test
    fun hiddenFromRecentsPreservesManualHeartRateOnTaskRemoved() {
        val controller = KeepHeartRateLeaseController()
        controller.onManualToggle(true)

        assertTrue(controller.shouldPreserveOnTaskRemoved(hiddenFromRecents = true, nowMillis = 1_000L))
        assertFalse(controller.shouldPreserveOnTaskRemoved(hiddenFromRecents = false, nowMillis = 1_000L))
    }

    @Test
    fun activeKeepLeasePreservesHeartRateOnTaskRemovedEvenWhenNotHidden() {
        val controller = KeepHeartRateLeaseController()
        controller.onKeepAcquire(nowMillis = 1_000L, ttlMillis = 45_000L)

        assertTrue(controller.shouldPreserveOnTaskRemoved(hiddenFromRecents = false, nowMillis = 10_000L))
        assertFalse(controller.shouldPreserveOnTaskRemoved(hiddenFromRecents = false, nowMillis = 46_000L))
    }

    @Test
    fun keepLeaseStartsAndStopsAutomaticallyWhenManualIsOff() {
        val controller = KeepHeartRateLeaseController()

        assertTrue(controller.onKeepAcquire(nowMillis = 1_000L, ttlMillis = 45_000L))
        assertTrue(controller.shouldMonitor(nowMillis = 20_000L))
        assertTrue(controller.onKeepRenew(nowMillis = 20_000L, ttlMillis = 45_000L))
        assertTrue(controller.isKeepLeaseActive(nowMillis = 60_000L))

        assertTrue(controller.onKeepRelease())
        assertFalse(controller.shouldMonitor(nowMillis = 60_001L))
    }

    @Test
    fun keepReleaseDoesNotStopManualHeartRate() {
        val controller = KeepHeartRateLeaseController()
        controller.onManualToggle(true)
        controller.onKeepAcquire(nowMillis = 1_000L, ttlMillis = 45_000L)

        assertFalse(controller.onKeepRelease())
        assertTrue(controller.shouldMonitor(nowMillis = 2_000L))
    }

    @Test
    fun manualOffOverridesActiveLeaseAndBlocksStaleRenew() {
        val controller = KeepHeartRateLeaseController()
        controller.onKeepAcquire(nowMillis = 1_000L, ttlMillis = 45_000L)

        assertFalse(controller.onManualToggle(false))
        assertFalse(controller.shouldMonitor(nowMillis = 2_000L))
        assertFalse(controller.onKeepRenew(nowMillis = 3_000L, ttlMillis = 45_000L))
        assertFalse(controller.shouldMonitor(nowMillis = 3_000L))
    }

    @Test
    fun leaseTimeoutStopsMonitoringWhenKeepDisappearsWithoutRelease() {
        val controller = KeepHeartRateLeaseController()
        controller.onKeepAcquire(nowMillis = 1_000L, ttlMillis = 45_000L)

        assertFalse(controller.onLeaseTimeoutCheck(nowMillis = 45_999L))
        assertTrue(controller.onLeaseTimeoutCheck(nowMillis = 46_000L))
        assertFalse(controller.shouldMonitor(nowMillis = 46_000L))
    }

    @Test
    fun sessionResetClearsBothManualAndKeepLease() {
        val controller = KeepHeartRateLeaseController()
        controller.onManualToggle(true)
        controller.onKeepAcquire(nowMillis = 1_000L, ttlMillis = 45_000L)

        controller.onSessionReset()

        assertFalse(controller.isKeepLeaseActive(nowMillis = 2_000L))
        assertFalse(controller.shouldMonitor(nowMillis = 2_000L))
    }
}
