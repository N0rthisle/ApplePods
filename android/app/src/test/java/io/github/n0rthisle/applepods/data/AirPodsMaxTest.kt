package io.github.n0rthisle.applepods.data

import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.bluetooth.AACPManager
import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.bluetooth.AirPodsProximityModels
import io.github.n0rthisle.applepods.notifications.ConnectionCard
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsUiState
import io.github.n0rthisle.applepods.presentation.viewmodel.displayLevel
import io.github.n0rthisle.applepods.presentation.viewmodel.toEarbudsHomeState
import io.github.n0rthisle.applepods.services.EarbudConnectionPolicy
import io.github.n0rthisle.applepods.utils.batteryMetadata
import org.junit.Assert.*
import org.junit.Test

class AirPodsMaxTest {
    private val session = AacpConnectionSnapshot(9, true, "AA:BB:CC:DD:EE:FF")
    private val models = mapOf("A2096" to 0x0A20, "A3184" to 0x1F20, "A3454" to 0x2D20)
    private val battery = Battery(BatteryComponent.HEADPHONES, 57, BatteryStatus.NOT_CHARGING)
    // Single-headset packet layout reported in librepods-org/librepods#767.
    private val full = byteArrayOf(4, 0, 4, 0, 4, 0, 1, 1, 1, 100, 2, 1)

    @Test fun proximityAndDeviceInformationResolveTheSameModel() {
        for ((number, pid) in models) {
            val adv = byteArrayOf(7, 25, 1, (pid shr 8).toByte(), pid.toByte()) + ByteArray(22)
            val variant = requireNotNull(AirPodsProximityModels.maxVariant(adv))
            assertEquals(number, variant.number)
            assertTrue(AirPodsProximityModels.getModelName(adv).startsWith("AirPods Max"))
            val info = byteArrayOf(4, 0, 4, 0, 29, 0, 1, 0) +
                "header\u0000Renamed\u0000$number\u0000Apple\u0000".encodeToByteArray()
            val parsed = AACPManager().parseInformationPacket(info)
            assertEquals(number, parsed.modelNumber)
            val model = AirPodsModels.getModelByModelNumber(parsed.modelNumber) as AirPodsMax
            assertEquals(variant, model.variant)
            assertEquals(number == "A3454", Capability.ADAPTIVE_AUDIO in model.capabilities)
            assertEquals(number == "A3454", Capability.ADAPTIVE_VOLUME in model.capabilities)
            assertEquals(number == "A3454", Capability.CONVERSATION_AWARENESS in model.capabilities)
            assertTrue(Capability.LISTENING_MODE in model.capabilities)
            assertFalse(Capability.STEM_CONFIG in model.capabilities)
            assertFalse(Capability.SWIPE_FOR_VOLUME in model.capabilities)
            assertFalse(Capability.HEARING_AID in model.capabilities)
        }
    }

    @Test fun bleUsesPrimaryLevelAndIgnoresPhantomCase() {
        // Sanitized Lightning capture from SpriteOvO/AirPodsDesktop#250.
        val adv = byteArrayOf(7, 25, 1, 10, 32, 34, 4, 0x80.toByte(), 1, 15, 69) + ByteArray(16)
        val decoded = AirPodsProximityModels.headsetBattery(adv, null)
        assertEquals(battery.copy(level = 40), decoded)
        adv[6] = 0x3f
        assertNull(AirPodsProximityModels.headsetBattery(adv, null))
        assertEquals(battery.copy(status = BatteryStatus.CHARGING),
            AirPodsProximityModels.headsetBattery(adv, byteArrayOf(0, 0xb9.toByte(), 0, 0)))
    }

    @Test fun maxBatteryNeverMixesWithEarbudSamples() {
        val owner = AirPodsNotifications.BatteryNotification()
        val earbuds = byteArrayOf(4, 0, 4, 0, 4, 0, 3, 2, 1, 90, 2, 1, 4, 1, 81, 2, 1, 8, 1, 47, 1, 1)
        assertTrue(owner.setBattery(earbuds))
        assertEquals(listOf(81, 90, 47), owner.getBattery().map { it.level })
        assertTrue(owner.setBattery(full))
        assertEquals(listOf(battery.copy(level = 100)), owner.getBattery())
        assertEquals(mapOf(18 to "100", 19 to "false"), batteryMetadata(owner.getBattery()))
        assertTrue(owner.setBattery(full.copyOf().apply { this[9] = 0; this[10] = 1 }))
        assertEquals(mapOf(18 to "0", 19 to "true"), batteryMetadata(owner.getBattery()))
        assertTrue(owner.setBattery(earbuds))
        assertEquals(listOf(4, 2, 8), owner.getBattery().map { it.component })
    }

    @Test fun rejectedFramesDoNotReplaceLastSample() {
        val owner = AirPodsNotifications.BatteryNotification()
        assertTrue(owner.setBattery(full))
        for (size in 0 until full.size) assertFalse(owner.setBattery(full.copyOf(size)))
        for (i in listOf(0, 4, 6, 7)) assertFalse(owner.setBattery(full.copyOf().apply { this[i] = 0 }))
        assertFalse(owner.setBattery(full + 0))
        assertFalse(owner.setBattery(full.copyOf(17).apply { this[6] = 2; this[12] = 1 }))
        assertEquals(listOf(battery.copy(level = 100)), owner.getBattery())
        assertTrue(owner.setBattery(full.copyOf().apply { this[9] = -1 }))
        assertNull(owner.getBattery().single().displayLevel())
        assertTrue(batteryMetadata(owner.getBattery()).isEmpty())
    }

    @Test fun singleBatteryBeforeInformationDoesNotGrantControlsOrShowEarbuds() {
        val state = AirPodsUiState(isLocallyConnected = true, battery = listOf(battery))
        val home = state.toEarbudsHomeState("A3048")
        assertTrue(home.overEar)
        assertEquals(R.drawable.airpods_max_usbc_buds, home.budsImage)
        assertFalse(home.controlsReady)
        assertTrue(home.capabilities.isEmpty())
        val card = requireNotNull(ConnectionCard.from(session, "", null, state.battery, 2))
        assertEquals("电量 57%", card.batteryText)
        assertNull(card.target)
    }

    @Test fun listeningModeUnlocksMaxWithoutWaitingForOptionalControls() {
        for (number in models.keys) {
            val model = requireNotNull(AirPodsModels.getModelByModelNumber(number))
            val ui = AirPodsUiState(
                instance = AirPodsInstance("Renamed", model, number, "serial", null, null, null, null, null),
                capabilities = model.capabilities, isLocallyConnected = true,
                offListeningMode = false, battery = listOf(battery),
            )
            assertFalse(ui.initialControlsReady)
            assertFalse(ui.copy(hasSavedControlSnapshot = true).toEarbudsHomeState().controlsReady)
            val adaptive = mapOf(ControlCommandIdentifiers.LISTENING_MODE to byteArrayOf(4))
            assertEquals(number == "A3454", ui.copy(controlStates = adaptive).initialControlsReady)
            val controls = mapOf(ControlCommandIdentifiers.LISTENING_MODE to byteArrayOf(2))
            val home = ui.copy(controlStates = controls, confirmedControlStates = controls).toEarbudsHomeState()
            assertTrue(home.controlsReady)
            assertTrue(home.overEar)
            assertNull(home.microphone)
            assertNull(home.conversationAwareness)
            assertEquals(1, home.serialNumbers.size)
            assertEquals(number != "A3454", home.showOffMode)
            val card = requireNotNull(ConnectionCard.from(session, "", model, home.battery, 2))
            assertEquals("电量 57%", card.batteryText)
            assertEquals(model.budsRes, card.image)
            assertEquals(if (number == "A3454") NoiseControlMode.ADAPTIVE else NoiseControlMode.TRANSPARENCY, card.target)
        }
    }

    @Test fun headphonesIgnoreUnusedWearSlotAndClosedEarbudCase() {
        val ear = AirPodsNotifications.EarDetection()
        ear.setStatus(byteArrayOf(4, 0, 4, 0, 6, 0, 1, 0), overEar = true)
        assertFalse(ear.status.contains(0.toByte()))
        ear.setStatus(byteArrayOf(4, 0, 4, 0, 6, 0, 0), overEar = true)
        assertEquals(1, ear.status.count { it.toInt() == 0 })
        val policy = EarbudConnectionPolicy()
        policy.onProximity(false, false, false, true, true, 80, 90)
        assertFalse(policy.canConnectControl)
        policy.onHeadphones()
        assertTrue(policy.canConnectControl)
        assertTrue(policy.canConnectAudio)
    }
}
