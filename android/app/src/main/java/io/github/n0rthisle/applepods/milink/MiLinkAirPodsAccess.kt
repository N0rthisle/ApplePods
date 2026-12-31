/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.milink

import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.utils.SpatialAudioMode

/** A read for one request/broadcast, never a second device-state cache. */
internal data class MiLinkAirPodsState(
    val address: String,
    val name: String,
    val connection: AacpConnectionSnapshot,
    val connected: Boolean,
    val batteries: List<Battery>,
    val ancMode: Int,
    // The saved selection, not the platform's transient actual head-tracking mode.
    val spatialAudioMode: SpatialAudioMode,
    val modelNumber: String = "",
) {
    val controlSessionAvailable: Boolean
        get() = connected && connection.connected &&
            address.equals(connection.deviceAddress, ignoreCase = true)
}

internal fun interface MiLinkAirPodsStateSource {
    fun readState(): MiLinkAirPodsState
}

/** Implementations recheck the captured session before executing either operation. */
internal interface MiLinkAirPodsControls {
    fun setAncMode(connection: AacpConnectionSnapshot, mode: Int): Boolean
    fun setSpatialAudioMode(
        connection: AacpConnectionSnapshot,
        mode: SpatialAudioMode,
    ): SpatialAudioChange
}

internal enum class SpatialAudioChange { REJECTED, CHANGED, UNCHANGED }
