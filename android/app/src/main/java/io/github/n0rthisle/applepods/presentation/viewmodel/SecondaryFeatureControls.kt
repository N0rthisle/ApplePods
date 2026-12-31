/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.viewmodel

import androidx.compose.runtime.mutableStateOf
import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.ATTHandles
import io.github.n0rthisle.applepods.bluetooth.AttSettingsState
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.data.acceptsSettings
import io.github.n0rthisle.applepods.data.StemAction
import io.github.n0rthisle.applepods.data.parseHearingAidSettingsResponse
import io.github.n0rthisle.applepods.data.parseTransparencySettingsResponse
import io.github.n0rthisle.applepods.data.sendHearingAidSettings
import io.github.n0rthisle.applepods.data.sendTransparencySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

enum class ListeningMode { Off, NoiseCancellation, Transparency, Adaptive }

enum class LoudSoundReductionAvailability { UNAVAILABLE, LOADING, AVAILABLE }

internal val AirPodsUiState.microphoneSelection: Int?
    get() = if (!isLocallyConnected) null else
        controlStates[ControlCommandIdentifiers.MIC_MODE]?.firstOrNull()?.toInt()?.takeIf { it in 0..2 } ?: 0

// 2C 02 00 00 00 loses trailing padding in the AACP decoder. With assist off,
// this is a disabled state, not an incomplete report. Never infer enabled from one byte.
internal fun Map<ControlCommandIdentifiers, ByteArray>.hearingEnabled(): Boolean? {
    val aid = get(ControlCommandIdentifiers.HEARING_AID) ?: return null
    val assist = get(ControlCommandIdentifiers.HEARING_ASSIST_CONFIG)?.firstOrNull()?.toInt() ?: return null
    if (assist !in 0..2) return null
    return when (aid.firstOrNull()?.toInt()) {
        2 -> if (assist != 1) false else null
        1 -> when (aid.getOrNull(1)?.toInt()) {
            1 -> assist == 1
            0, 2 -> false
            else -> null
        }
        else -> null
    }
}

internal val AirPodsUiState.loudSoundReductionAvailability: LoudSoundReductionAvailability
    get() = when {
        !isLocallyConnected || !vendorIdHook -> LoudSoundReductionAvailability.UNAVAILABLE
        loudSoundReductionKnown || ATTHandles.LOUD_SOUND_REDUCTION in savedAtt -> LoudSoundReductionAvailability.AVAILABLE
        attSettingsState == AttSettingsState.CONNECTING || attSettingsState == AttSettingsState.READING ->
            LoudSoundReductionAvailability.LOADING
        else -> LoudSoundReductionAvailability.UNAVAILABLE
    }

data class AudioAdjustmentsState(
    val enabled: Boolean = true,
    val amplification: Float,
    val balance: Float,
    val tone: Float,
    val ambientNoiseReduction: Float,
    val conversationBoost: Boolean,
    val leftEqualizer: List<Float>,
    val rightEqualizer: List<Float>,
)

data class SecondaryFeatureState(
    val connected: Boolean,
    val capabilities: Set<Capability>,
    val vendorIdHook: Boolean,
    val pressSpeed: Int?,
    val holdDuration: Int?,
    val singleBudNoiseCancellation: Boolean?,
    val toneVolume: Float?,
    val volumeSwipeEnabled: Boolean?,
    val volumeSwipeSpeed: Int?,
    val adaptiveStrength: Float?,
    val loudSoundReduction: Boolean?,
    val hearingProtection: Boolean?,
    val microphoneMode: Int?,
    val callControlFlipped: Boolean?,
    val listeningModes: Set<ListeningMode>?,
    val leftAction: StemAction,
    val rightAction: StemAction,
    val offListeningMode: Boolean,
    val hearingAidEnabled: Boolean?,
    val amplificationSwipe: Boolean?,
    val hearingAid: AudioAdjustmentsState?,
    val transparency: AudioAdjustmentsState?,
    val hearingControlsConfirmed: Boolean = false,
    val protectionConfirmed: Boolean = false,
    val amplificationSwipeConfirmed: Boolean = false,
    val reductionConfirmed: Boolean = false,
    val hearingSettingsConfirmed: Boolean = false,
    val listeningModesConfirmed: Boolean = false,
    val loudSoundReductionAvailability: LoudSoundReductionAvailability = LoudSoundReductionAvailability.UNAVAILABLE,
    val connectionGeneration: Long = 0,
    val attSettingsState: AttSettingsState = AttSettingsState.DISCONNECTED,
) {
    internal val canToggleHearingAid: Boolean
        get() = connected && vendorIdHook && hearingControlsConfirmed && (hearingAidEnabled == true || attSettingsReadFinished)

    internal val attSettingsReadFinished: Boolean
        get() = attSettingsState == AttSettingsState.READY || attSettingsState == AttSettingsState.UNAVAILABLE
}

internal fun AirPodsUiState.secondaryFeatureState(): SecondaryFeatureState {
    fun value(id: ControlCommandIdentifiers): Int? = if (isLocallyConnected) {
        controlStates[id]?.firstOrNull()?.toInt()?.and(0xff)
    } else null
    fun enabled(id: ControlCommandIdentifiers): Boolean? = value(id)?.let { it == 1 }
    fun display(handle: ATTHandles, live: ByteArray): ByteArray? {
        if (!isLocallyConnected) return null
        return live.takeIf(handle::acceptsSettings) ?: savedAtt[handle]?.takeIf(handle::acceptsSettings)
    }
    val aid = display(ATTHandles.HEARING_AID, hearingAidData)?.let(::parseHearingAidSettingsResponse)
    val transparency = display(ATTHandles.TRANSPARENCY, transparencyData)?.let(::parseTransparencySettingsResponse)
    val hearingAidEnabled = if (isLocallyConnected) controlStates.hearingEnabled() else null
    val listening = value(ControlCommandIdentifiers.LISTENING_MODE_CONFIGS)?.let { modes ->
        ListeningMode.entries.filterTo(mutableSetOf()) { modes and it.protocolBit != 0 }
    }
    return SecondaryFeatureState(
        connected = isLocallyConnected, capabilities = capabilities, vendorIdHook = vendorIdHook,
        pressSpeed = value(ControlCommandIdentifiers.DOUBLE_CLICK_INTERVAL),
        holdDuration = value(ControlCommandIdentifiers.CLICK_HOLD_INTERVAL),
        singleBudNoiseCancellation = enabled(ControlCommandIdentifiers.ONE_BUD_ANC_MODE),
        toneVolume = value(ControlCommandIdentifiers.CHIME_VOLUME)?.toFloat(),
        volumeSwipeEnabled = enabled(ControlCommandIdentifiers.VOLUME_SWIPE_MODE),
        volumeSwipeSpeed = value(ControlCommandIdentifiers.VOLUME_SWIPE_INTERVAL),
        adaptiveStrength = value(ControlCommandIdentifiers.AUTO_ANC_STRENGTH)?.let { 100f - it },
        loudSoundReduction = when {
            !isLocallyConnected -> null
            loudSoundReductionKnown -> loudSoundReductionEnabled
            else -> savedAtt[ATTHandles.LOUD_SOUND_REDUCTION]?.firstOrNull()?.let { it.toInt() == 1 }
        },
        hearingControlsConfirmed = isLocallyConnected && confirmedControlStates.hearingEnabled() != null,
        protectionConfirmed = isLocallyConnected && ControlCommandIdentifiers.PPE_TOGGLE_CONFIG in confirmedControlStates,
        amplificationSwipeConfirmed = isLocallyConnected && ControlCommandIdentifiers.HPS_GAIN_SWIPE in confirmedControlStates,
        reductionConfirmed = isLocallyConnected && vendorIdHook && loudSoundReductionKnown,
        hearingSettingsConfirmed = isLocallyConnected && vendorIdHook && ATTHandles.HEARING_AID.acceptsSettings(hearingAidData),
        hearingProtection = enabled(ControlCommandIdentifiers.PPE_TOGGLE_CONFIG),
        microphoneMode = microphoneSelection,
        callControlFlipped = if (isLocallyConnected) controlStates[ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG]
            ?.getOrNull(1)?.let { it.toInt() == 2 } else null,
        listeningModes = listening, leftAction = leftAction, rightAction = rightAction,
        offListeningMode = offListeningMode, hearingAidEnabled = hearingAidEnabled,
        listeningModesConfirmed = isLocallyConnected &&
            ControlCommandIdentifiers.LISTENING_MODE_CONFIGS in confirmedControlStates,
        loudSoundReductionAvailability = loudSoundReductionAvailability,
        connectionGeneration = connectionGeneration,
        attSettingsState = attSettingsState,
        amplificationSwipe = enabled(ControlCommandIdentifiers.HPS_GAIN_SWIPE),
        hearingAid = aid?.let { AudioAdjustmentsState(amplification = it.netAmplification, balance = it.balance,
            tone = it.leftTone, ambientNoiseReduction = it.leftAmbientNoiseReduction,
            conversationBoost = it.leftConversationBoost, leftEqualizer = it.leftEQ.toList(), rightEqualizer = it.rightEQ.toList()) },
        transparency = transparency?.let { AudioAdjustmentsState(enabled = it.enabled, amplification = it.netAmplification,
            balance = it.balance, tone = it.leftTone, ambientNoiseReduction = it.leftAmbientNoiseReduction,
            conversationBoost = it.leftConversationBoost, leftEqualizer = it.leftEQ.toList(), rightEqualizer = it.rightEQ.toList()) },
    )
}

private val ListeningMode.protocolBit: Int
    get() = when (this) {
        ListeningMode.Off -> 1
        ListeningMode.NoiseCancellation -> 2
        ListeningMode.Transparency -> 4
        ListeningMode.Adaptive -> 8
    }

/** Stateless UI projection and semantic actions over the existing ViewModel state owner. */
class SecondaryFeatureControls(private val viewModel: AirPodsViewModel, private val scope: CoroutineScope) {
    val states = viewModel.uiState.map { it.secondaryFeatureState() }.distinctUntilChanged()
    val currentState: SecondaryFeatureState get() = viewModel.uiState.value.secondaryFeatureState()
    private var adaptiveJob: Job? = null
    private var toneJob: Job? = null
    private val hearingAidJob = mutableStateOf<Job?>(null)
    private var transparencyJob: Job? = null

    private fun canEdit(id: ControlCommandIdentifiers): Boolean = viewModel.uiState.value.let {
        it.isLocallyConnected && it.controlStates[id]?.isNotEmpty() == true
    }
    private fun setValue(id: ControlCommandIdentifiers, value: Int) {
        if (canEdit(id)) viewModel.setControlCommandInt(id, value)
    }
    private fun setEnabled(id: ControlCommandIdentifiers, enabled: Boolean) {
        if (canEdit(id)) viewModel.setControlCommandBoolean(id, enabled)
    }

    fun setPressSpeed(value: Int) = setValue(ControlCommandIdentifiers.DOUBLE_CLICK_INTERVAL, value.coerceIn(0, 2))
    fun setHoldDuration(value: Int) = setValue(ControlCommandIdentifiers.CLICK_HOLD_INTERVAL, value.coerceIn(0, 2))
    fun setSingleBudNoiseCancellation(enabled: Boolean) = setEnabled(ControlCommandIdentifiers.ONE_BUD_ANC_MODE, enabled)
    fun setVolumeSwipeEnabled(enabled: Boolean) = setEnabled(ControlCommandIdentifiers.VOLUME_SWIPE_MODE, enabled)
    fun setVolumeSwipeSpeed(value: Int) = setValue(ControlCommandIdentifiers.VOLUME_SWIPE_INTERVAL, value.coerceIn(1, 3))
    fun setMicrophoneMode(value: Int) = viewModel.setMicrophoneMode(value)
    fun setHearingProtection(enabled: Boolean) {
        if (currentState.protectionConfirmed) setEnabled(ControlCommandIdentifiers.PPE_TOGGLE_CONFIG, enabled)
    }
    fun setAmplificationSwipe(enabled: Boolean) {
        if (currentState.amplificationSwipeConfirmed) setEnabled(ControlCommandIdentifiers.HPS_GAIN_SWIPE, enabled)
    }

    fun setCallControlFlipped(flipped: Boolean) {
        if (canEdit(ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG)) {
            viewModel.setControlCommandValue(ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG,
                if (flipped) byteArrayOf(0, 2) else byteArrayOf(0, 3))
        }
    }

    fun setLoudSoundReduction(enabled: Boolean) {
        if (currentState.reductionConfirmed) {
            viewModel.setATTCharacteristicValue(ATTHandles.LOUD_SOUND_REDUCTION, byteArrayOf(if (enabled) 1 else 0))
        }
    }

    fun setToneVolume(volume: Float) {
        toneJob?.cancel()
        val origin = viewModel.uiState.value
        toneJob = scope.launch {
            delay(100)
            if (canEdit(ControlCommandIdentifiers.CHIME_VOLUME) && sameConnectedDevice(origin)) {
                viewModel.setControlCommandValue(ControlCommandIdentifiers.CHIME_VOLUME, byteArrayOf(volume.coerceIn(0f, 100f).toInt().toByte(), 0x50))
            }
        }
    }

    fun setAdaptiveStrength(strength: Float) {
        adaptiveJob?.cancel()
        val origin = viewModel.uiState.value
        adaptiveJob = scope.launch {
            delay(150)
            if (sameConnectedDevice(origin)) {
                setValue(ControlCommandIdentifiers.AUTO_ANC_STRENGTH, (100 - strength.coerceIn(0f, 100f)).toInt())
            }
        }
    }

    fun setLongPressAction(side: String, action: StemAction) = viewModel.setLongPressAction(side, action)
    fun toggleListeningMode(mode: ListeningMode) {
        if (canEdit(ControlCommandIdentifiers.LISTENING_MODE_CONFIGS)) viewModel.toggleListeningMode(mode.protocolBit)
    }

    fun setHearingAidEnabled(enabled: Boolean) {
        if (!currentState.canToggleHearingAid) return
        viewModel.setControlCommandValue(ControlCommandIdentifiers.HEARING_AID, byteArrayOf(1, if (enabled) 1 else 2))
        viewModel.setControlCommandByte(ControlCommandIdentifiers.HEARING_ASSIST_CONFIG, if (enabled) 1 else 2)
        if (enabled && ATTHandles.TRANSPARENCY.acceptsSettings(viewModel.uiState.value.transparencyData)) {
            currentState.transparency?.let { setTransparency(it.copy(enabled = false)) }
        }
    }

    fun setHearingAid(settings: AudioAdjustmentsState) {
        val source = viewModel.uiState.value
        val original = parseHearingAidSettingsResponse(source.hearingAidData) ?: return
        if (!source.isLocallyConnected || !source.vendorIdHook) return
        val next = original.copy(
            leftEQ = settings.leftEqualizer.toFloatArray(), rightEQ = settings.rightEqualizer.toFloatArray(),
            leftAmplification = settings.amplification + if (settings.balance < 0) -settings.balance else 0f,
            rightAmplification = settings.amplification + if (settings.balance > 0) settings.balance else 0f,
            leftTone = settings.tone, rightTone = settings.tone,
            leftConversationBoost = settings.conversationBoost, rightConversationBoost = settings.conversationBoost,
            leftAmbientNoiseReduction = settings.ambientNoiseReduction, rightAmbientNoiseReduction = settings.ambientNoiseReduction,
            netAmplification = settings.amplification, balance = settings.balance,
        )
        sendHearingAidSettings(source.hearingAidData.copyOf(), next, hearingAidJob, { handle, bytes ->
            if (sameConnectedDevice(source)) viewModel.setATTCharacteristicValue(handle, bytes)
        }, scope)
    }

    fun setHearingTestEqualizer(left: List<Float>, right: List<Float>) {
        val source = viewModel.uiState.value
        val original = parseHearingAidSettingsResponse(source.hearingAidData) ?: return
        if (!source.isLocallyConnected || !source.vendorIdHook || left.size != 8 || right.size != 8) return
        sendHearingAidSettings(source.hearingAidData.copyOf(), original.copy(leftEQ = left.toFloatArray(), rightEQ = right.toFloatArray()),
            hearingAidJob, { handle, bytes -> if (sameConnectedDevice(source)) viewModel.setATTCharacteristicValue(handle, bytes) }, scope)
    }

    fun setTransparency(settings: AudioAdjustmentsState) {
        val source = viewModel.uiState.value
        if (!source.isLocallyConnected || !source.vendorIdHook || source.transparencyData.size < 100) return
        val original = parseTransparencySettingsResponse(source.transparencyData) ?: return
        val next = original.copy(enabled = settings.enabled,
            leftEQ = settings.leftEqualizer.toFloatArray(), rightEQ = settings.rightEqualizer.toFloatArray(),
            leftAmplification = settings.amplification + if (settings.balance < 0) -settings.balance else 0f,
            rightAmplification = settings.amplification + if (settings.balance > 0) settings.balance else 0f,
            leftTone = settings.tone, rightTone = settings.tone,
            leftConversationBoost = settings.conversationBoost, rightConversationBoost = settings.conversationBoost,
            leftAmbientNoiseReduction = settings.ambientNoiseReduction, rightAmbientNoiseReduction = settings.ambientNoiseReduction,
            netAmplification = settings.amplification, balance = settings.balance)
        transparencyJob?.cancel()
        transparencyJob = sendTransparencySettings({ handle, bytes ->
            if (sameConnectedDevice(source)) viewModel.setATTCharacteristicValue(handle, bytes)
        }, next, scope)
    }

    fun cancelPendingOperations() {
        adaptiveJob?.cancel()
        adaptiveJob = null
        toneJob?.cancel()
        toneJob = null
        hearingAidJob.value?.cancel()
        hearingAidJob.value = null
        transparencyJob?.cancel()
        transparencyJob = null
    }

    internal suspend fun awaitPendingAttEdits() {
        listOfNotNull(hearingAidJob.value, transparencyJob).joinAll()
    }

    private fun sameConnectedDevice(origin: AirPodsUiState): Boolean = viewModel.uiState.value.let {
        it.isLocallyConnected && it.controlDeviceAddress == origin.controlDeviceAddress &&
            it.connectionGeneration == origin.connectionGeneration
    }
}
