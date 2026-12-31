/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.presentation.viewmodel

import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.data.AirPods4ANC
import io.github.n0rthisle.applepods.data.AirPodsInstance
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.services.CurrentSessionControls
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialControlStateTest {
    private val adaptive = ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG
    private val listening = ControlCommandIdentifiers.LISTENING_MODE
    private val deviceAddress = "AA:BB:CC:DD:EE:FF"
    private val connection = AacpConnectionSnapshot(7, true, deviceAddress)

    @Test fun listeningModeFollowsAirPodsConfirmationAcrossAllControlSurfaces() {
        fun state(reported: Int) = knownModelState().withSessionControls(CurrentSessionControls(
            connection, savedControls = mapOf(listening to byteArrayOf(3)),
            currentControls = mapOf(listening to byteArrayOf(2)),
            confirmedControls = mapOf(listening to byteArrayOf(reported.toByte())),
        ))
        assertEquals(4, state(4).ancMode)
        assertEquals(2, state(2).ancMode)
        assertEquals(4, state(4).toEarbudsHomeState().noiseMode!!.ordinal + 1)
    }

    @Test fun completeSavedSnapshotDisplaysControlsBeforeAnyCurrentReply() {
        val controls = mapOf(
            listening to byteArrayOf(2),
            adaptive to byteArrayOf(1),
            ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG to byteArrayOf(2),
            ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG to byteArrayOf(1),
        )

        val state = knownModelState().withSessionControls(CurrentSessionControls(connection, controls))

        assertTrue(state.initialControlsReady)
        assertTrue(state.toEarbudsHomeState().controlsReady)
        assertTrue(state.hasSavedControlSnapshot)
        assertTrue(state.confirmedControlStates.isEmpty())
        assertEquals(2, state.ancMode)
    }

    @Test fun partialSavedSnapshotDisplaysKnownSettingsWhileOtherValuesRemainUnknown() {
        val state = knownModelState().withSessionControls(CurrentSessionControls(
            connection, savedControls = mapOf(adaptive to byteArrayOf(1)),
        ))

        val home = state.toEarbudsHomeState()
        assertFalse(state.initialControlsReady)
        assertTrue(home.controlsReady)
        assertEquals(true, home.personalizedVolume)
        assertNull(home.conversationAwareness)
        assertNull(home.noiseMode)
        assertEquals("自动切换", home.microphone)
    }

    @Test fun partialHearingRefreshCannotMixSessionsAndLiveMicrophoneWins() {
        val aid = ControlCommandIdentifiers.HEARING_AID
        val assist = ControlCommandIdentifiers.HEARING_ASSIST_CONFIG
        val mic = ControlCommandIdentifiers.MIC_MODE
        val saved = mapOf(aid to byteArrayOf(1, 1), assist to byteArrayOf(1), mic to byteArrayOf(2))
        val first = mapOf(aid to byteArrayOf(2), mic to byteArrayOf(-1))
        val partial = AirPodsUiState().withSessionControls(CurrentSessionControls(connection, saved, first, first))
        assertEquals(true, partial.secondaryFeatureState().hearingAidEnabled)
        assertFalse(partial.secondaryFeatureState().hearingControlsConfirmed)
        assertEquals(2, partial.secondaryFeatureState().microphoneMode)
        val complete = first + mapOf(assist to byteArrayOf(0), mic to byteArrayOf(1))
        val updated = partial.withSessionControls(CurrentSessionControls(connection, saved, complete, complete))
        assertEquals(false, updated.secondaryFeatureState().hearingAidEnabled)
        assertTrue(updated.secondaryFeatureState().hearingControlsConfirmed)
        assertEquals(1, updated.secondaryFeatureState().microphoneMode)
        assertEquals("始终使用右耳", updated.toEarbudsHomeState().microphone)
    }

    @Test fun freshReplyReplacesOnlyItsSavedField() {
        val saved = mapOf(adaptive to byteArrayOf(1), listening to byteArrayOf(3))
        val fresh = mapOf(adaptive to byteArrayOf(2))

        val state = AirPodsUiState().withSessionControls(CurrentSessionControls(
            connection, savedControls = saved, currentControls = fresh, confirmedControls = fresh,
        ))

        assertArrayEquals(byteArrayOf(2), state.controlStates[adaptive])
        assertArrayEquals(byteArrayOf(3), state.controlStates[listening])
        assertEquals(setOf(adaptive), state.confirmedControlStates.keys)
        assertArrayEquals(byteArrayOf(2), state.confirmedControlStates[adaptive])
    }

    @Test fun onlyTheSameActiveSessionRetainsAnUnconfirmedUiEdit() {
        val pending = AirPodsUiState(
            isLocallyConnected = true, connectionGeneration = connection.generation,
            controlDeviceAddress = deviceAddress, controlStates = mapOf(adaptive to byteArrayOf(2)),
        )
        val saved = mapOf(adaptive to byteArrayOf(1))

        val same = pending.withSessionControls(CurrentSessionControls(
            connection.copy(deviceAddress = deviceAddress.lowercase()), savedControls = saved,
        ))
        assertArrayEquals(byteArrayOf(2), same.controlStates[adaptive])
        for (changed in listOf(connection.copy(generation = 8), connection.copy(connected = false))) {
            val state = pending.withSessionControls(CurrentSessionControls(
                changed, savedControls = saved,
                currentControls = if (changed.connected) emptyMap() else mapOf(adaptive to byteArrayOf(2)),
                confirmedControls = if (changed.connected) emptyMap() else mapOf(adaptive to byteArrayOf(2)),
            ))
            assertArrayEquals(byteArrayOf(1), state.controlStates[adaptive])
            assertTrue(state.confirmedControlStates.isEmpty())
        }
    }

    @Test fun aDifferentDeviceDoesNotInheritControlsOrDerivedModes() {
        val previous = AirPodsUiState(
            isLocallyConnected = true, connectionGeneration = connection.generation,
            controlDeviceAddress = deviceAddress,
            controlStates = mapOf(adaptive to byteArrayOf(1), listening to byteArrayOf(2)),
            ancMode = 2, dynamicEndOfCharge = true,
        )

        val state = previous.withSessionControls(CurrentSessionControls(
            connection.copy(deviceAddress = "11:22:33:44:55:66"),
            savedControls = mapOf(ControlCommandIdentifiers.MIC_MODE to byteArrayOf(1)),
        ))

        assertFalse(adaptive in state.controlStates)
        assertFalse(listening in state.controlStates)
        assertEquals(3, state.ancMode)
        assertFalse(state.dynamicEndOfCharge)
        assertEquals("11:22:33:44:55:66", state.controlDeviceAddress)
    }

    @Test fun aMissingAddressCannotAssociateAnyOldOrIncomingSettingsWithADevice() {
        val old = AirPodsUiState(
            isLocallyConnected = true, connectionGeneration = connection.generation,
            controlDeviceAddress = deviceAddress, controlStates = mapOf(adaptive to byteArrayOf(1)),
        )
        val values = mapOf(adaptive to byteArrayOf(2))
        for (address in listOf(null, "", "  ")) {
            val state = old.withSessionControls(CurrentSessionControls(
                connection.copy(deviceAddress = address), values, values, values,
            ))
            assertTrue(state.controlStates.isEmpty())
            assertTrue(state.confirmedControlStates.isEmpty())
            assertFalse(state.hasSavedControlSnapshot)
            assertNull(state.controlDeviceAddress)
        }
    }

    @Test fun emptyIncomingValuesDoNotEraseSavedOrPendingSettings() {
        val previous = AirPodsUiState(
            isLocallyConnected = true, connectionGeneration = connection.generation,
            controlDeviceAddress = deviceAddress, controlStates = mapOf(adaptive to byteArrayOf(2)),
        )

        val state = previous.withSessionControls(CurrentSessionControls(
            connection,
            savedControls = mapOf(adaptive to byteArrayOf(1), listening to byteArrayOf(3)),
            currentControls = mapOf(adaptive to byteArrayOf(), listening to byteArrayOf()),
            confirmedControls = mapOf(adaptive to byteArrayOf()),
        ))

        assertArrayEquals(byteArrayOf(2), state.controlStates[adaptive])
        assertArrayEquals(byteArrayOf(3), state.controlStates[listening])
        assertTrue(state.confirmedControlStates.isEmpty())
    }

    @Test fun mergedSettingsDoNotShareTheirSourceArrays() {
        val savedValue = byteArrayOf(1)
        val currentValue = byteArrayOf(2)
        val pendingValue = byteArrayOf(3)
        val confirmedValue = byteArrayOf(2)
        val microphone = ControlCommandIdentifiers.MIC_MODE
        val previous = AirPodsUiState(
            isLocallyConnected = true, connectionGeneration = connection.generation,
            controlDeviceAddress = deviceAddress, controlStates = mapOf(listening to pendingValue),
        )

        val state = previous.withSessionControls(CurrentSessionControls(connection,
            savedControls = mapOf(microphone to savedValue),
            currentControls = mapOf(adaptive to currentValue),
            confirmedControls = mapOf(adaptive to confirmedValue),
        ))
        savedValue[0] = 9
        currentValue[0] = 9
        pendingValue[0] = 9
        confirmedValue[0] = 9

        assertArrayEquals(byteArrayOf(1), state.controlStates[microphone])
        assertArrayEquals(byteArrayOf(2), state.controlStates[adaptive])
        assertArrayEquals(byteArrayOf(3), state.controlStates[listening])
        assertArrayEquals(byteArrayOf(2), state.confirmedControlStates[adaptive])
        state.controlStates.getValue(adaptive)[0] = 8
        assertArrayEquals(byteArrayOf(2), state.confirmedControlStates[adaptive])
    }

    @Test fun changingSessionsClearsLiveBatteryHeartRateAndAttData() {
        val live = AirPodsUiState(
            isLocallyConnected = true, connectionGeneration = connection.generation,
            controlDeviceAddress = deviceAddress,
            battery = listOf(Battery(BatteryComponent.LEFT, 73, BatteryStatus.NOT_CHARGING)),
            heartRateEnabled = true, heartRateStreaming = true, heartRateBpm = 84,
            loudSoundReductionKnown = true, loudSoundReductionEnabled = true,
            hearingAidData = byteArrayOf(1), transparencyData = byteArrayOf(2),
        )
        val saved = mapOf(adaptive to byteArrayOf(1))
        for (changed in listOf(connection.copy(generation = 8), connection.copy(connected = false),
            connection.copy(deviceAddress = "11:22:33:44:55:66"))) {
            val state = live.withSessionControls(CurrentSessionControls(changed, savedControls = saved))
            assertTrue(state.battery.isEmpty())
            assertNull(state.heartRateBpm)
            assertFalse(state.heartRateStreaming)
            assertFalse(state.loudSoundReductionKnown)
            assertTrue(state.hearingAidData.isEmpty())
            assertTrue(state.transparencyData.isEmpty())
        }
        val same = live.withSessionControls(CurrentSessionControls(connection, savedControls = saved))
        assertEquals(live.battery, same.battery)
        assertEquals(84, same.heartRateBpm)
        assertTrue(same.heartRateStreaming)
        assertTrue(same.loudSoundReductionKnown)
    }

    private fun knownModelState(): AirPodsUiState {
        val model = AirPods4ANC()
        return AirPodsUiState(capabilities = model.capabilities,
            instance = AirPodsInstance("AirPods", model, "A3056", null, null, null, null, null, null))
    }

    @Test
    fun unknownSettingIsNotReadyToDisplayAsDisabled() {
        assertFalse(areInitialControlsReady(true, setOf(Capability.ADAPTIVE_VOLUME), emptyMap()))
        assertFalse(areInitialControlsReady(true, setOf(Capability.ADAPTIVE_VOLUME),
            mapOf(adaptive to byteArrayOf())))
    }

    @Test
    fun confirmedDisabledSettingIsReady() {
        assertTrue(areInitialControlsReady(true, setOf(Capability.ADAPTIVE_VOLUME),
            mapOf(adaptive to byteArrayOf(2))))
    }

    @Test
    fun unknownModelCannotChooseWhichSettingsAreReady() {
        assertFalse(areInitialControlsReady(false, emptySet(), emptyMap()))
    }

    @Test
    fun unsupportedControlsDoNotHoldUpReadiness() {
        assertTrue(areInitialControlsReady(true, setOf(Capability.LISTENING_MODE),
            mapOf(ControlCommandIdentifiers.LISTENING_MODE to byteArrayOf(3))))
    }

    @Test
    fun loudSoundReductionDoesNotRequireAnUnreportedAllowOffOption() {
        assertTrue(areInitialControlsReady(true, setOf(Capability.LOUD_SOUND_REDUCTION), emptyMap()))
    }

    @Test
    fun eachSupportedMainScreenProtocolControlMustBeKnown() {
        val requirements = mapOf(
            Capability.LISTENING_MODE to ControlCommandIdentifiers.LISTENING_MODE,
            Capability.ADAPTIVE_VOLUME to adaptive,
            Capability.CONVERSATION_AWARENESS to ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG,
            Capability.SLEEP_DETECTION to ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG
        )
        val complete = requirements.values.associateWith { byteArrayOf(1) }
        assertTrue(areInitialControlsReady(true, requirements.keys, complete))
        for (missing in requirements.values) {
            assertFalse(areInitialControlsReady(true, requirements.keys, complete - missing))
        }
    }
}
