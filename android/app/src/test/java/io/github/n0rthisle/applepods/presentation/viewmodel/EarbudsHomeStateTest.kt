package io.github.n0rthisle.applepods.presentation.viewmodel

import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.data.NoiseControlMode
import io.github.n0rthisle.applepods.data.AirPodsInstance
import io.github.n0rthisle.applepods.data.AirPodsModels
import io.github.n0rthisle.applepods.data.AirPodsPro2Lightning
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.services.readCurrentSessionBattery
import org.junit.Assert.*
import org.junit.Test

class EarbudsHomeStateTest {
    private val sample = Battery(BatteryComponent.LEFT, 73, BatteryStatus.NOT_CHARGING)

    private fun knownModelState(): AirPodsUiState = AirPodsUiState(
        isLocallyConnected = true,
        instance = AirPodsInstance("AirPods", AirPodsPro2Lightning(), "A2698", null, null, null, null, null, null),
        capabilities = setOf(Capability.LISTENING_MODE, Capability.ADAPTIVE_VOLUME),
    )

    @Test fun firstFrameUsesLastKnownImagesWithoutRestoringConnectionOrControls() {
        val initial = AirPodsUiState(hasSavedControlSnapshot = true)
        for (model in AirPodsModels.models) {
            for (number in model.modelNumber) {
                val home = initial.toEarbudsHomeState(number)
                assertEquals(number, model.budsRes, home.budsImage)
                assertEquals(number, model.leftBudsRes, home.leftImage)
                assertEquals(number, model.rightBudsRes, home.rightImage)
                assertEquals(number, model.caseRes, home.caseImage)
                assertFalse(home.connected)
                assertFalse(home.controlsReady)
                assertTrue(home.capabilities.isEmpty())
            }
        }
    }

    @Test fun currentModelOverridesOlderArtworkEvenAfterDisconnect() {
        val current = knownModelState()
        val expected = current.toEarbudsHomeState()
        assertEquals(expected, current.toEarbudsHomeState("A3063"))
        val disconnected = current.withUiConnection(false, 1)
        assertEquals(expected.leftImage, disconnected.toEarbudsHomeState("A3063").leftImage)
        assertEquals(expected.rightImage, disconnected.toEarbudsHomeState("A3063").rightImage)
    }

    @Test fun missingOrUnrecognizedHistoryUsesDefaultArtwork() {
        val defaults = EarbudsHomeState()
        for (number in listOf(null, "", "unknown")) {
            val home = AirPodsUiState().toEarbudsHomeState(number)
            assertEquals(defaults.budsImage, home.budsImage)
            assertEquals(defaults.leftImage, home.leftImage)
            assertEquals(defaults.rightImage, home.rightImage)
            assertEquals(defaults.caseImage, home.caseImage)
        }
    }

    @Test fun aPartialSavedSnapshotOpensControlsWithoutInventingMissingValues() {
        val state = knownModelState().copy(hasSavedControlSnapshot = true, controlStates = mapOf(
            ControlCommandIdentifiers.LISTENING_MODE to byteArrayOf(2),
        ))
        assertFalse(state.initialControlsReady)
        val home = state.toEarbudsHomeState()
        assertTrue(home.controlsReady)
        assertTrue(home.controlsSyncing)
        assertEquals(NoiseControlMode.NOISE_CANCELLATION, home.noiseMode)
        assertNull(home.personalizedVolume)
        assertTrue(home.battery.isEmpty())
        assertNull(home.heartRateBpm)
    }

    @Test fun aSavedSnapshotCannotOpenControlsForAnUnknownModel() {
        assertFalse(AirPodsUiState(hasSavedControlSnapshot = true).toEarbudsHomeState().controlsReady)
    }

    @Test fun synchronizationFinishesOnlyAfterCurrentSessionConfirmations() {
        val values = mapOf(
            ControlCommandIdentifiers.LISTENING_MODE to byteArrayOf(2),
            ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG to byteArrayOf(1),
        )
        val cached = knownModelState().copy(hasSavedControlSnapshot = true, controlStates = values)
        assertTrue(cached.toEarbudsHomeState().controlsReady)
        assertTrue(cached.toEarbudsHomeState().controlsSyncing)
        assertFalse(cached.copy(confirmedControlStates = values).toEarbudsHomeState().controlsSyncing)
        assertTrue(cached.copy(confirmedControlStates = values).withUiConnection(true, 2)
            .toEarbudsHomeState().controlsSyncing)
    }

    @Test fun absentAndDisconnectedBatteriesAreUnknownButValidZeroIsPreserved() {
        assertNull(sample.copy(status = BatteryStatus.DISCONNECTED).displayLevel())
        assertNull(sample.copy(level = -1).displayLevel())
        assertNull(sample.copy(level = 255).displayLevel())
        assertEquals(0, sample.copy(level = 0).displayLevel())
    }

    @Test fun aNewConnectionGenerationCannotReuseBatterySamples() {
        assertTrue(batteryForCurrentSession(1, 2, true, listOf(sample)).isEmpty())
        assertTrue(batteryForCurrentSession(2, 2, false, listOf(sample)).isEmpty())
        assertEquals(listOf(sample), batteryForCurrentSession(2, 2, true, listOf(sample)))
    }

    @Test fun aDisconnectedHomeDoesNotDisplayCachedBatteryOrHeartRate() {
        val home = AirPodsUiState(isLocallyConnected = false, battery = listOf(sample),
            heartRateEnabled = true, heartRateStreaming = true, heartRateBpm = 84).toEarbudsHomeState()
        assertTrue(home.battery.isEmpty())
        assertNull(home.heartRateBpm)
    }

    @Test fun unknownModelDoesNotImpersonateAProModelOrNoiseMode() {
        val home = AirPodsUiState().toEarbudsHomeState()
        assertTrue(home.capabilities.isEmpty())
        assertFalse(home.controlsReady)
        assertNull(home.noiseMode)
        assertNull(home.personalizedVolume)
        assertNull(home.microphone)
    }

    @Test fun returnedNoiseModeMapsToTheExistingProtocolOrder() {
        listOf(NoiseControlMode.OFF, NoiseControlMode.NOISE_CANCELLATION,
            NoiseControlMode.TRANSPARENCY, NoiseControlMode.ADAPTIVE).forEachIndexed { index, expected ->
            val home = AirPodsUiState(controlStates = mapOf(
                ControlCommandIdentifiers.LISTENING_MODE to byteArrayOf((index + 1).toByte())
            )).toEarbudsHomeState()
            assertEquals(expected, home.noiseMode)
        }
    }

    @Test fun adaptiveNoiseAmountInvertsTheEarbudsStrengthScale() {
        for ((strength, noiseAmount) in listOf(0 to 100f, 50 to 50f, 100 to 0f)) {
            val home = knownModelState().copy(controlStates = mapOf(
                ControlCommandIdentifiers.AUTO_ANC_STRENGTH to byteArrayOf(strength.toByte())
            )).toEarbudsHomeState()
            assertEquals(noiseAmount, home.adaptiveStrength)
        }
    }

    @Test fun missingAndInvalidAdaptiveStrengthRemainUnknown() {
        assertNull(knownModelState().toEarbudsHomeState().adaptiveStrength)
        for (bytes in listOf(byteArrayOf(), byteArrayOf(101), byteArrayOf(255.toByte()))) {
            val home = knownModelState().copy(controlStates = mapOf(
                ControlCommandIdentifiers.AUTO_ANC_STRENGTH to bytes
            )).toEarbudsHomeState()
            assertNull(home.adaptiveStrength)
        }
    }

    @Test fun cachedBatteryBroadcastsAndOldSessionsCannotBecomeCurrentSamples() {
        assertFalse(acceptBatterySample(true, 7, false, 7))
        assertFalse(acceptBatterySample(true, 7, true, 6))
        assertFalse(acceptBatterySample(false, 7, true, 7))
        assertTrue(acceptBatterySample(true, 7, true, 7))
    }

    @Test fun transientAttDataExpiresWithTheSessionWhilePreferencesRemain() {
        val state = AirPodsUiState(isLocallyConnected = true, connectionGeneration = 9,
            loudSoundReductionKnown = true, loudSoundReductionEnabled = true,
            hearingAidData = byteArrayOf(1, 2), transparencyData = byteArrayOf(3, 4),
            automaticEarDetectionEnabled = false, offListeningMode = false)
        for (expired in listOf(state.withUiConnection(false, 9), state.withUiConnection(true, 10))) {
            assertFalse(expired.loudSoundReductionKnown)
            assertTrue(expired.hearingAidData.isEmpty())
            assertTrue(expired.transparencyData.isEmpty())
            assertFalse(expired.automaticEarDetectionEnabled)
            assertFalse(expired.offListeningMode)
        }
        val retained = state.withUiConnection(true, 9)
        assertTrue(retained.loudSoundReductionKnown)
        assertArrayEquals(state.hearingAidData, retained.hearingAidData)
    }

    @Test fun reenteringAnActiveSessionCanReadItsExistingRealSample() {
        val connection = AacpConnectionSnapshot(generation = 14, connected = true, deviceAddress = "current")
        val original = listOf(sample)
        assertEquals(original, readCurrentSessionBattery(14, { connection }, { original }))
        assertEquals(original, readCurrentSessionBattery(14, { connection }, { original }))
        assertTrue(readCurrentSessionBattery(null, { connection }) { error("An unverified cache must not be read") }.isEmpty())
        assertTrue(readCurrentSessionBattery(13, { connection }) { error("A previous device's cache must not be read") }.isEmpty())
    }

    @Test fun aConnectionChangeDuringBatteryReadDiscardsTheResult() {
        var connection = AacpConnectionSnapshot(generation = 14, connected = true)
        val changedDevice = readCurrentSessionBattery(14, { connection }) {
            connection = connection.copy(generation = 15)
            listOf(sample)
        }
        assertTrue(changedDevice.isEmpty())
        connection = AacpConnectionSnapshot(generation = 14, connected = true)
        val disconnected = readCurrentSessionBattery(14, { connection }) {
            connection = connection.copy(connected = false)
            listOf(sample)
        }
        assertTrue(disconnected.isEmpty())
    }
}
