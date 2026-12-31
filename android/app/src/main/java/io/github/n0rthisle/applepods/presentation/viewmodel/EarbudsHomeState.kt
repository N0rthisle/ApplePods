/*
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.viewmodel

import androidx.compose.runtime.Immutable
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.AttSettingsState
import io.github.n0rthisle.applepods.data.AirPodsModels
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.data.NoiseControlMode
import io.github.n0rthisle.applepods.data.StemAction

/** A derived presentation snapshot. The ViewModel's existing uiState remains the sole state owner. */
@Immutable
data class EarbudsHomeState(
    val name: String = "AirPods",
    val modelName: String = "",
    val modelNumber: String = "",
    val serialNumbers: List<String> = listOf("—", "—", "—"),
    val firmware: String = "",
    val overEar: Boolean = false,
    val budsImage: Int = R.drawable.airpods_pro_2_buds,
    val leftImage: Int = R.drawable.airpods_pro_2_left,
    val rightImage: Int = R.drawable.airpods_pro_2_right,
    val caseImage: Int = R.drawable.airpods_pro_2_case,
    val connected: Boolean = false,
    val requestingConnection: Boolean = false,
    val connectionFeedback: String? = null,
    val hasBluetoothPermission: Boolean = true,
    val hasSavedDevice: Boolean = false,
    val controlsReady: Boolean = false,
    val controlsSyncing: Boolean = false,
    val capabilities: Set<Capability> = emptySet(),
    val battery: List<Battery> = emptyList(),
    val noiseMode: NoiseControlMode? = null,
    val adaptiveStrength: Float? = null,
    val showOffMode: Boolean = true,
    val personalizedVolume: Boolean? = null,
    val conversationAwareness: Boolean? = null,
    val sleepDetection: Boolean? = null,
    val optimizedCharging: Boolean? = null,
    val microphone: String? = null,
    val callControlsFlipped: Boolean? = null,
    val leftAction: StemAction = StemAction.CYCLE_NOISE_CONTROL_MODES,
    val rightAction: StemAction = StemAction.CYCLE_NOISE_CONTROL_MODES,
    val automaticEarDetection: Boolean = true,
    val automaticConnection: Boolean = true,
    val headGesturesEnabled: Boolean = true,
    val vendorBridgeAvailable: Boolean = false,
    val heartRateEnabled: Boolean = false,
    val heartRateStreaming: Boolean = false,
    val heartRateBpm: Int? = null,
)

@Immutable
data class EarbudsHomeActions(
    val setNoiseMode: (NoiseControlMode) -> Unit = {},
    val setAdaptiveStrength: (Float) -> Unit = {},
    val setPersonalizedVolume: (Boolean) -> Unit = {},
    val setConversationAwareness: (Boolean) -> Unit = {},
    val setSleepDetection: (Boolean) -> Unit = {},
    val setOptimizedCharging: (Boolean) -> Unit = {},
    val setOffListeningMode: (Boolean) -> Unit = {},
    val setAutomaticEarDetection: (Boolean) -> Unit = {},
    val setAutomaticConnection: (Boolean) -> Unit = {},
    val setHeartRateMonitoring: (Boolean) -> Unit = {},
    val reconnect: () -> Unit = {},
    val disconnect: () -> Unit = {},
    val openBluetoothSettings: () -> Unit = {},
    val openAppPermissions: () -> Unit = {},
)

@Immutable
data class EarbudsHomeNavigation(
    val rename: () -> Unit = {},
    val hearingProtection: () -> Unit = {},
    val hearingAid: () -> Unit = {},
    val leftLongPress: () -> Unit = {},
    val rightLongPress: () -> Unit = {},
    val equalizer: () -> Unit = {},
    val headTracking: () -> Unit = {},
    val accessibility: () -> Unit = {},
    val version: () -> Unit = {},
    val callControl: (String) -> Unit = {},
    val microphone: () -> Unit = {},
)

fun AirPodsUiState.toEarbudsHomeState(savedImageModelNumber: String? = null): EarbudsHomeState {
    fun enabled(id: ControlCommandIdentifiers) = controlStates[id]?.firstOrNull()?.let { it == 1.toByte() }
    // History supplies artwork only, even before the service binds.
    val headsetSample = battery.singleOrNull()?.component == BatteryComponent.HEADPHONES
    val imageModel = instance?.model ?: savedImageModelNumber?.let(AirPodsModels::getModelByModelNumber)
        ?.takeIf { !headsetSample || Capability.OVER_EAR in it.capabilities }
    val overEar = imageModel?.capabilities?.contains(Capability.OVER_EAR) == true ||
        (instance == null && headsetSample)
    return EarbudsHomeState(
        name = deviceName.ifBlank { "AirPods" },
        modelName = modelName,
        modelNumber = actualModel,
        overEar = overEar,
        serialNumbers = List(if (overEar) 1 else 3) { serialNumbers.getOrNull(it)?.takeIf(String::isNotBlank) ?: "—" },
        firmware = if (overEar) version3.ifBlank { version1.ifBlank { version2 } } else version3,
        budsImage = imageModel?.budsRes ?: if (overEar) R.drawable.airpods_max_usbc_buds else R.drawable.airpods_pro_2_buds,
        leftImage = imageModel?.leftBudsRes ?: R.drawable.airpods_pro_2_left,
        rightImage = imageModel?.rightBudsRes ?: R.drawable.airpods_pro_2_right,
        caseImage = imageModel?.caseRes ?: R.drawable.airpods_pro_2_case,
        connected = isLocallyConnected,
        requestingConnection = connectionRequested,
        connectionFeedback = connectionFeedback,
        hasBluetoothPermission = hasBluetoothPermission,
        hasSavedDevice = hasSavedDevice,
        controlsReady = initialControlsReady || (!overEar && instance != null && hasSavedControlSnapshot),
        controlsSyncing = isLocallyConnected && !initialControlsConfirmed,
        capabilities = capabilities,
        battery = battery.takeIf { isLocallyConnected }.orEmpty(),
        noiseMode = controlStates[ControlCommandIdentifiers.LISTENING_MODE]?.firstOrNull()
            ?.toInt()?.let { NoiseControlMode.entries.getOrNull(it - 1) },
        adaptiveStrength = controlStates[ControlCommandIdentifiers.AUTO_ANC_STRENGTH]?.firstOrNull()
            ?.toInt()?.and(0xff)?.takeIf { it in 0..100 }?.let { 100f - it },
        showOffMode = allowsOffMode,
        personalizedVolume = enabled(ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG),
        conversationAwareness = enabled(ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG),
        sleepDetection = enabled(ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG),
        optimizedCharging = enabled(ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE),
        microphone = if (overEar) null else when (microphoneSelection) {
            0 -> "自动切换"
            1 -> "始终使用右耳"
            2 -> "始终使用左耳"
            else -> null
        },
        callControlsFlipped = controlStates[ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG]?.getOrNull(1)?.let { it == 2.toByte() },
        leftAction = leftAction,
        rightAction = rightAction,
        automaticEarDetection = automaticEarDetectionEnabled,
        automaticConnection = automaticConnectionEnabled,
        headGesturesEnabled = headGesturesEnabled,
        vendorBridgeAvailable = vendorIdHook,
        heartRateEnabled = heartRateEnabled,
        heartRateStreaming = heartRateStreaming,
        heartRateBpm = heartRateBpm.takeIf { isLocallyConnected && heartRateEnabled && heartRateStreaming },
    )
}

/** A disconnected or invalid sample is unknown; a valid zero remains zero. */
internal fun Battery.displayLevel(): Int? = level.takeIf { it in 0..100 && status != BatteryStatus.DISCONNECTED }

internal fun batteryForCurrentSession(
    previousGeneration: Long,
    currentGeneration: Long,
    connected: Boolean,
    samples: List<Battery>,
): List<Battery> = samples.takeIf { connected && previousGeneration == currentGeneration }.orEmpty()

internal fun acceptBatterySample(
    connected: Boolean,
    currentGeneration: Long,
    freshFromEarbuds: Boolean,
    sampleGeneration: Long,
): Boolean = connected && freshFromEarbuds && currentGeneration == sampleGeneration

/** Clear only transient presentation data when the observed connection changes. */
internal fun AirPodsUiState.withUiConnection(connected: Boolean, generation: Long): AirPodsUiState {
    val sameSession = connected && connectionGeneration == generation
    return copy(
        isLocallyConnected = connected,
        connectionGeneration = generation,
        confirmedControlStates = confirmedControlStates.takeIf { sameSession }.orEmpty(),
        battery = batteryForCurrentSession(connectionGeneration, generation, connected, battery),
        heartRateBpm = heartRateBpm.takeIf { sameSession },
        heartRateStreaming = heartRateStreaming && sameSession,
        savedAtt = savedAtt.takeIf { sameSession }.orEmpty(),
        loudSoundReductionKnown = loudSoundReductionKnown && sameSession,
        loudSoundReductionEnabled = loudSoundReductionEnabled && sameSession,
        hearingAidData = hearingAidData.takeIf { sameSession } ?: EMPTY_BYTE_ARRAY,
        transparencyData = transparencyData.takeIf { sameSession } ?: EMPTY_BYTE_ARRAY,
        attSettingsState = attSettingsState.takeIf { sameSession } ?: AttSettingsState.DISCONNECTED,
    )
}
