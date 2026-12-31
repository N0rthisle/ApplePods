package io.github.n0rthisle.applepods.xiaomifix

import android.bluetooth.BluetoothProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AirPodsRadioGuardTest {
    private val guard = AirPodsRadioGuard()
    private val start = 1_000L

    @Test fun scanOrUnknownProfileStateAloneDoesNotImplyReconnect() {
        assertFalse(guard.active(start))
        guard.markActivity(start)
        guard.onProfileState("A", -1, start)
        assertTrue(guard.active(start))
        assertFalse(guard.hasProfileEvidence(start, false))
        assertFalse(guard.hasProfileEvidence(start, true))
    }

    @Test fun laterScansDoNotExtendAConfirmedDisconnect() {
        guard.markActivity(start)
        guard.onProfileState("A", BluetoothProfile.STATE_DISCONNECTED, start)
        val expiry = start + AirPodsRadioGuard.WINDOW_MS
        guard.markActivity(expiry - 1)
        assertTrue(guard.hasProfileEvidence(expiry - 1, true))
        assertTrue(guard.active(expiry))
        assertFalse(guard.hasProfileEvidence(expiry, false))
    }

    @Test fun profileEventsCoverProxyStartupAndYieldToLiveState() {
        for (state in listOf(BluetoothProfile.STATE_CONNECTING, BluetoothProfile.STATE_CONNECTED)) {
            guard.onProfileState("A", state, start)
            assertTrue(guard.hasProfileEvidence(start, false))
            assertFalse(guard.hasProfileEvidence(start, true))
        }
        guard.onProfileState("A", BluetoothProfile.STATE_DISCONNECTING, start)
        assertFalse(guard.hasProfileEvidence(start, false))
    }

    @Test fun reconnectCompletionIsPerDevice() {
        guard.onProfileState("A", BluetoothProfile.STATE_DISCONNECTED, start)
        guard.onProfileState("B", BluetoothProfile.STATE_CONNECTED, start)
        assertTrue(guard.hasProfileEvidence(start, true))
        guard.onProfileState("A", BluetoothProfile.STATE_CONNECTED, start + 1)
        assertFalse(guard.hasProfileEvidence(start + 1, true))
    }

    @Test fun guardAndPendingEventExpireAtThreeMinutes() {
        guard.markActivity(start)
        guard.onProfileState("A", BluetoothProfile.STATE_CONNECTED, start)
        assertTrue(guard.active(start + 179_999))
        assertFalse(guard.active(start + 180_000))
        assertFalse(guard.hasProfileEvidence(start + 180_000, false))
    }
}
