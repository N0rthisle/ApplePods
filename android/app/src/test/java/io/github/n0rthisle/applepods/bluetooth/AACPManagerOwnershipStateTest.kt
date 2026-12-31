package io.github.n0rthisle.applepods.bluetooth

import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AACPManagerOwnershipStateTest {
    @Test
    fun outgoingOwnershipRequestDoesNotPretendAirPodsConfirmedIt() {
        assertFalse(
            AACPManager.shouldApplyControlStatusImmediately(
                ControlCommandIdentifiers.OWNS_CONNECTION,
                confirmedByAirPods = false
            )
        )
    }

    @Test
    fun receivedOwnershipAndOtherOutgoingControlsStillUpdateState() {
        assertTrue(
            AACPManager.shouldApplyControlStatusImmediately(
                ControlCommandIdentifiers.OWNS_CONNECTION,
                confirmedByAirPods = true
            )
        )
        assertTrue(
            AACPManager.shouldApplyControlStatusImmediately(
                ControlCommandIdentifiers.LISTENING_MODE,
                confirmedByAirPods = false
            )
        )
    }
}
