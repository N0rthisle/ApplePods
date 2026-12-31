/*
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.viewmodel

import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.AttSettingsState
import io.github.n0rthisle.applepods.bluetooth.AACPManager
import io.github.n0rthisle.applepods.bluetooth.ATTHandles
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecondaryFeatureStateTest {
    @Test
    fun disabledAppleDeviceEmulationMakesLoudSoundReductionUnavailable() {
        val base = AirPodsUiState(isLocallyConnected = true, vendorIdHook = false,
            attSettingsState = AttSettingsState.READING)
        assertEquals(LoudSoundReductionAvailability.UNAVAILABLE, base.secondaryFeatureState().loudSoundReductionAvailability)
        assertEquals(LoudSoundReductionAvailability.UNAVAILABLE,
            base.copy(loudSoundReductionKnown = true).secondaryFeatureState().loudSoundReductionAvailability)
    }

    @Test
    fun loudSoundReductionOnlyLoadsWhileAnActualReadIsInProgress() {
        val base = AirPodsUiState(isLocallyConnected = true, vendorIdHook = true)
        for (status in listOf(AttSettingsState.CONNECTING, AttSettingsState.READING)) {
            assertEquals(LoudSoundReductionAvailability.LOADING,
                base.copy(attSettingsState = status).secondaryFeatureState().loudSoundReductionAvailability)
        }
        for (status in listOf(AttSettingsState.READY, AttSettingsState.UNAVAILABLE, AttSettingsState.DISCONNECTED)) {
            assertEquals(LoudSoundReductionAvailability.UNAVAILABLE,
                base.copy(attSettingsState = status).secondaryFeatureState().loudSoundReductionAvailability)
        }
        val reported = base.copy(attSettingsState = AttSettingsState.READY,
            loudSoundReductionKnown = true, loudSoundReductionEnabled = true)
        assertEquals(LoudSoundReductionAvailability.AVAILABLE, reported.secondaryFeatureState().loudSoundReductionAvailability)
        assertEquals(true, reported.secondaryFeatureState().loudSoundReduction)
        assertEquals(LoudSoundReductionAvailability.UNAVAILABLE,
            reported.withUiConnection(true, 2).secondaryFeatureState().loudSoundReductionAvailability)
    }

    @Test
    fun microphoneDefaultsToAutomaticWithoutSeedingTheSession() {
        val base = AirPodsUiState(isLocallyConnected = true)
        assertEquals(0, base.secondaryFeatureState().microphoneMode)
        assertEquals("自动切换", base.toEarbudsHomeState().microphone)
        assertTrue(base.controlStates.isEmpty())
        assertTrue(base.confirmedControlStates.isEmpty())
        for (value in listOf(0, 1, 2)) {
            val reported = base.copy(controlStates = mapOf(ControlCommandIdentifiers.MIC_MODE to byteArrayOf(value.toByte())))
            assertEquals(value, reported.secondaryFeatureState().microphoneMode)
        }
        assertEquals(0, base.copy(controlStates = mapOf(ControlCommandIdentifiers.MIC_MODE to byteArrayOf(0xff.toByte())))
            .secondaryFeatureState().microphoneMode)
    }

    @Test
    fun missingControlsRemainUnknown() {
        val state = AirPodsUiState(isLocallyConnected = true).secondaryFeatureState()
        assertNull(state.pressSpeed)
        assertNull(state.singleBudNoiseCancellation)
        assertNull(state.callControlFlipped)
        assertNull(state.hearingAidEnabled)
        assertNull(state.hearingAid)
    }

    @Test
    fun confirmedDisabledControlIsDistinctFromUnknown() {
        val state = AirPodsUiState(isLocallyConnected = true, controlStates = mapOf(
            ControlCommandIdentifiers.ONE_BUD_ANC_MODE to byteArrayOf(2),
            ControlCommandIdentifiers.DOUBLE_CLICK_INTERVAL to byteArrayOf(0),
        )).secondaryFeatureState()
        assertEquals(false, state.singleBudNoiseCancellation)
        assertEquals(0, state.pressSpeed)
    }

    @Test
    fun loudSoundReductionNeedsAnActualCharacteristicReport() {
        val base = AirPodsUiState(isLocallyConnected = true, loudSoundReductionEnabled = false)
        assertNull(base.secondaryFeatureState().loudSoundReduction)
        assertEquals(false, base.copy(loudSoundReductionKnown = true).secondaryFeatureState().loudSoundReduction)
        assertEquals(true, base.copy(loudSoundReductionKnown = true, loudSoundReductionEnabled = true)
            .secondaryFeatureState().loudSoundReduction)
        assertNull(base.copy(isLocallyConnected = false, loudSoundReductionKnown = true)
            .secondaryFeatureState().loudSoundReduction)
    }

    @Test
    fun disconnectedScreenDoesNotDisplayRetainedDeviceControls() {
        val state = AirPodsUiState(isLocallyConnected = false, controlStates = mapOf(
            ControlCommandIdentifiers.MIC_MODE to byteArrayOf(2),
            ControlCommandIdentifiers.AUTO_ANC_STRENGTH to byteArrayOf(90),
            ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG to byteArrayOf(0, 2),
        ), hearingAidData = ByteArray(104), transparencyData = ByteArray(104)).secondaryFeatureState()
        assertFalse(state.connected)
        assertNull(state.microphoneMode)
        assertNull(state.adaptiveStrength)
        assertNull(state.callControlFlipped)
        assertNull(state.hearingAid)
        assertNull(state.transparency)
    }

    @Test
    fun partialTransparencySnapshotIsUnavailableWithoutParsingPastEnd() {
        for (size in listOf(0, 49, 50, 99)) {
            assertNull(AirPodsUiState(isLocallyConnected = true, transparencyData = ByteArray(size))
                .secondaryFeatureState().transparency)
        }
    }

    @Test
    fun pro3DisabledHearingReportWorksAfterZeroPaddingIsRemoved() {
        fun decode(id: Int, first: Int, second: Int = 0) = AACPManager.ControlCommand.fromByteArray(
            byteArrayOf(4, 0, 4, 0, 9, 0, id.toByte(), first.toByte(), second.toByte(), 0, 0)
        ).value
        val aid = ControlCommandIdentifiers.HEARING_AID
        val assist = ControlCommandIdentifiers.HEARING_ASSIST_CONFIG
        val pair = mapOf(aid to decode(0x2c, 2), assist to decode(0x33, 0))
        assertEquals(false, pair.hearingEnabled())
        assertEquals(false, (pair + (aid to decode(0x2c, 1, 2))).hearingEnabled())
        assertNull((pair + (aid to byteArrayOf(1))).hearingEnabled())
        assertNull((pair + (aid to byteArrayOf(-1))).hearingEnabled())
        val cached = AirPodsUiState(isLocallyConnected = true, vendorIdHook = true,
            controlStates = pair, attSettingsState = AttSettingsState.READING)
        assertEquals(false, cached.secondaryFeatureState().hearingAidEnabled)
        assertFalse(cached.secondaryFeatureState().canToggleHearingAid)
        val active = cached.copy(confirmedControlStates = pair)
        assertFalse(active.secondaryFeatureState().canToggleHearingAid)
        assertTrue(active.copy(attSettingsState = AttSettingsState.READY).secondaryFeatureState().canToggleHearingAid)
    }

    @Test fun savedAttIsDisplayOnlyAndNeverOverridesCurrentValuesOrCrossesSessions() {
        val cached = AirPodsUiState(isLocallyConnected = true, vendorIdHook = true, connectionGeneration = 4,
            attSettingsState = AttSettingsState.CONNECTING, savedAtt = mapOf(
                ATTHandles.LOUD_SOUND_REDUCTION to byteArrayOf(1),
                ATTHandles.HEARING_AID to ByteArray(104),
                ATTHandles.TRANSPARENCY to ByteArray(100)))
        val display = cached.secondaryFeatureState()
        assertTrue(display.hearingAid != null && display.transparency != null)
        assertEquals(true, display.loudSoundReduction)
        assertFalse(display.hearingSettingsConfirmed)
        assertFalse(display.reductionConfirmed)
        val current = cached.copy(loudSoundReductionKnown = true, loudSoundReductionEnabled = false,
            hearingAidData = ByteBuffer.allocate(104).order(ByteOrder.LITTLE_ENDIAN).putFloat(4, 5f).array())
            .secondaryFeatureState()
        assertEquals(false, current.loudSoundReduction)
        assertEquals(5f, current.hearingAid!!.leftEqualizer.first())
        assertTrue(current.hearingSettingsConfirmed && current.reductionConfirmed)
        assertTrue(cached.withUiConnection(false, 4).savedAtt.isEmpty())
        assertNull(cached.withUiConnection(true, 5).secondaryFeatureState().hearingAid)
    }

    @Test
    fun hearingEnableRequiresBothReportedControls() {
        val base = AirPodsUiState(isLocallyConnected = true, controlStates = mapOf(
            ControlCommandIdentifiers.HEARING_AID to byteArrayOf(1, 1),
        ))
        assertNull(base.secondaryFeatureState().hearingAidEnabled)
        val ready = base.copy(controlStates = base.controlStates +
            (ControlCommandIdentifiers.HEARING_ASSIST_CONFIG to byteArrayOf(1)))
        assertEquals(true, ready.secondaryFeatureState().hearingAidEnabled)
    }

    @Test
    fun listeningModeBitsArePresentedAsSemanticOptions() {
        val state = AirPodsUiState(isLocallyConnected = true, controlStates = mapOf(
            ControlCommandIdentifiers.LISTENING_MODE_CONFIGS to byteArrayOf(10),
        )).secondaryFeatureState()
        assertEquals(setOf(ListeningMode.NoiseCancellation, ListeningMode.Adaptive), state.listeningModes)
        assertFalse(state.listeningModesConfirmed)
    }

    @Test
    fun aCachedListeningMaskCanBeDisplayedButNeedsCurrentConfirmationForEditing() {
        val values = mapOf(ControlCommandIdentifiers.LISTENING_MODE_CONFIGS to byteArrayOf(10))
        val cached = AirPodsUiState(isLocallyConnected = true, controlStates = values)
        assertFalse(cached.secondaryFeatureState().listeningModesConfirmed)
        assertTrue(cached.copy(confirmedControlStates = values).secondaryFeatureState().listeningModesConfirmed)
        assertFalse(cached.copy(confirmedControlStates = values).withUiConnection(true, 1)
            .secondaryFeatureState().listeningModesConfirmed)
    }

    @Test
    fun hearingSnapshotPreservesChannelSpecificEqualizerValues() {
        val bytes = ByteArray(104)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (index in 0..7) {
            buffer.putFloat(4 + index * 4, index.toFloat())
            buffer.putFloat(52 + index * 4, (index + 10).toFloat())
        }
        buffer.putFloat(36, 0.2f)
        buffer.putFloat(84, 0.6f)
        buffer.putFloat(44, 1f)
        val state = AirPodsUiState(isLocallyConnected = true, hearingAidData = bytes).secondaryFeatureState()
        val hearing = requireNotNull(state.hearingAid)
        assertEquals((0..7).map(Int::toFloat), hearing.leftEqualizer)
        assertEquals((10..17).map(Int::toFloat), hearing.rightEqualizer)
        assertEquals(0.4f, hearing.amplification, 0.00001f)
        assertTrue(hearing.conversationBoost)
    }
}
