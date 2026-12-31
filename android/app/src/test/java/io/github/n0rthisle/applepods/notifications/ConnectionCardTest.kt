package io.github.n0rthisle.applepods.notifications

import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.data.AirPodsPro2USBC
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.data.NoiseControlMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectionCardTest {
    private val session = AacpConnectionSnapshot(4, true, "AA:BB:CC:DD:EE:FF")
    private val model = AirPodsPro2USBC()

    @Test fun targetFollowsCurrentDeviceMode() {
        for (mode in listOf(1, 3, 4)) assertEquals(
            NoiseControlMode.NOISE_CANCELLATION, ConnectionCard.switchTarget(mode, model.capabilities)
        )
        assertEquals(NoiseControlMode.ADAPTIVE, ConnectionCard.switchTarget(2, model.capabilities))
    }

    @Test fun noCommandUntilSupportedAndKnown() {
        for (mode in listOf(null, 0, 5)) assertNull(ConnectionCard.switchTarget(mode, model.capabilities))
        assertNull(ConnectionCard.switchTarget(3, emptySet()))
        assertNull(ConnectionCard.switchTarget(2, setOf(Capability.LISTENING_MODE)))
    }

    @Test fun levelsFollowComponents() {
        val samples = listOf(
            Battery(BatteryComponent.CASE, 34, BatteryStatus.CHARGING),
            Battery(BatteryComponent.RIGHT, 91, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.LEFT, 88, BatteryStatus.NOT_CHARGING)
        )
        val card = requireNotNull(ConnectionCard.from(session, "AirPods", model, samples, 2))
        assertEquals("左 88%  右 91%  盒 34%", card.batteryText)
        assertEquals(model.budsRes, card.image)
    }

    @Test fun unknownAndDisconnectedAreNotShownAsZero() {
        val samples = listOf(
            Battery(BatteryComponent.LEFT, 0, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.RIGHT, 110, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.CASE, 86, BatteryStatus.DISCONNECTED)
        )
        val card = requireNotNull(ConnectionCard.from(session, "", model, samples, null))
        assertEquals("左 0%  右 —", card.batteryText)
        assertEquals(model.name, card.name)
        assertNull(card.target)
    }

    @Test fun caseIsOmittedWhenUnavailableAndShownAtZeroPercent() {
        val budsOnly = listOf(
            Battery(BatteryComponent.LEFT, 100, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.RIGHT, 95, BatteryStatus.NOT_CHARGING),
        )
        assertEquals(
            "左 100%  右 95%",
            requireNotNull(ConnectionCard.from(session, "AirPods", model, budsOnly, null)).batteryText,
        )
        val invalidCase = budsOnly + Battery(BatteryComponent.CASE, -1, BatteryStatus.NOT_CHARGING)
        assertEquals(
            "左 100%  右 95%",
            requireNotNull(ConnectionCard.from(session, "AirPods", model, invalidCase, null)).batteryText,
        )
        val zeroCase = budsOnly + Battery(BatteryComponent.CASE, 0, BatteryStatus.NOT_CHARGING)
        assertEquals(
            "左 100%  右 95%  盒 0%",
            requireNotNull(ConnectionCard.from(session, "AirPods", model, zeroCase, null)).batteryText,
        )
    }

    @Test fun noCardForDisconnectedOrUnidentifiedSession() {
        for (state in listOf(session.copy(connected = false), session.copy(deviceAddress = null))) {
            assertNull(ConnectionCard.from(state, "", model, emptyList(), 2))
        }
    }
}
