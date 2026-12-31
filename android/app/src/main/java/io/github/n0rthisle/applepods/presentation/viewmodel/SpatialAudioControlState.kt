/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.viewmodel

import androidx.compose.runtime.Immutable
import io.github.n0rthisle.applepods.utils.SpatialAudioMode

@Immutable
data class SpatialAudioControlState(
    val mode: SpatialAudioMode = SpatialAudioMode.OFF,
    val enabled: Boolean = false,
    val capabilityChecked: Boolean = false,
    val spatializerAvailable: Boolean = false,
    val headTrackingAvailable: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
) {
    val visible: Boolean get() = enabled && capabilityChecked && spatializerAvailable
    val controlsEnabled: Boolean get() = visible && !busy
}

fun AppSettingsUiState.toSpatialAudioControlState() = SpatialAudioControlState(
    mode = spatialAudioMode,
    enabled = spatialAudioEnabled,
    capabilityChecked = spatialAudioCapabilityChecked,
    spatializerAvailable = spatializerAvailable,
    headTrackingAvailable = spatialAudioHelperAvailable,
    busy = spatialAudioEnabling,
    error = spatialAudioError,
)
