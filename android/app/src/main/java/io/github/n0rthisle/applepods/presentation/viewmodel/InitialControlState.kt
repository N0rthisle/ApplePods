/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.presentation.viewmodel

import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.data.EarbudSettingsSnapshotStore
import io.github.n0rthisle.applepods.services.CurrentSessionControls

/** Saved display values never establish a live session or confirm an outgoing edit. */
internal fun AirPodsUiState.withSessionControls(
    snapshot: CurrentSessionControls,
    pendingListeningMode: PendingListeningMode? = null,
    clearRetainedListeningMode: Boolean = false,
    revertListeningMode: Int? = null,
): AirPodsUiState {
    val connection = snapshot.connection
    val address = connection.deviceAddress?.trim()?.takeIf { it.isNotEmpty() }
    val sameSession = address != null && connection.connected && isLocallyConnected &&
        connection.generation == connectionGeneration &&
        address.equals(controlDeviceAddress, ignoreCase = true)
    val saved = if (address != null) snapshot.savedControls.nonEmptyCopies() else emptyMap()
    val current = if (address != null && connection.connected) {
        snapshot.currentControls.nonEmptyCopies()
    } else emptyMap()
    val retained = if (sameSession) controlStates.nonEmptyCopies() else emptyMap()
    val confirmed = if (address != null && connection.connected) {
        snapshot.confirmedControls.nonEmptyCopies()
    } else emptyMap()
    // AACP also emits outgoing writes. Keep the confirmed listening mode unless an active
    // optimistic home-screen switch is awaiting confirmation for this same session.
    val listening = ControlCommandIdentifiers.LISTENING_MODE
    val activePending = pendingListeningMode?.takeIf { it.matchesSession(connection) }
    val confirmedListening = confirmed.filterKeys { it == listening }.nonEmptyCopies()
    val shouldClearRetained = clearRetainedListeningMode || revertListeningMode != null
    val baseRetained = if (shouldClearRetained) retained - listening else retained
    val fallbackListening = if (activePending == null && revertListeningMode != null &&
        confirmedListening.isEmpty() && listening !in saved
    ) {
        mapOf(listening to byteArrayOf(revertListeningMode.toByte()))
    } else emptyMap()
    val pendingListening = activePending?.let {
        mapOf(listening to byteArrayOf(it.targetMode.toByte()))
    }.orEmpty()
    // Keep the last complete hearing pair until this session has both replies.
    val pair = EarbudSettingsSnapshotStore.HEARING_PAIR
    val fresh = if (current.keys.containsAll(pair)) current else current - pair
    val controls = saved + baseRetained + (fresh - listening) +
        fallbackListening + confirmedListening + pendingListening
    val connectionState = if (sameSession) {
        withUiConnection(connection.connected, connection.generation)
    } else {
        // A different address is a new session even if a caller reused its generation.
        withUiConnection(false, connection.generation)
            .withUiConnection(connection.connected, connection.generation)
    }
    return connectionState.copy(
        controlDeviceAddress = address,
        controlStates = controls,
        confirmedControlStates = confirmed,
        hasSavedControlSnapshot = saved.isNotEmpty(),
        ancMode = controls[ControlCommandIdentifiers.LISTENING_MODE]?.firstOrNull()?.toInt() ?: 3,
        dynamicEndOfCharge = controls[ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE]
            ?.firstOrNull() == 1.toByte(),
    )
}

private fun Map<ControlCommandIdentifiers, ByteArray>.nonEmptyCopies(): Map<ControlCommandIdentifiers, ByteArray> =
    filter { (id, value) -> value.isNotEmpty() &&
        (id != ControlCommandIdentifiers.MIC_MODE || value[0].toInt() in 0..2)
    }.mapValues { (_, value) -> value.copyOf() }

internal fun areInitialControlsReady(
    modelKnown: Boolean,
    capabilities: Set<Capability>,
    values: Map<ControlCommandIdentifiers, ByteArray>
): Boolean {
    if (!modelKnown) return false
    // Optional Max 2 controls may arrive separately or be absent on a particular firmware.
    if (Capability.OVER_EAR in capabilities) {
        val mode = values[ControlCommandIdentifiers.LISTENING_MODE]?.firstOrNull()?.toInt()
        return mode in 1..3 || (mode == 4 && Capability.ADAPTIVE_AUDIO in capabilities)
    }
    val required = buildSet {
        if (Capability.LISTENING_MODE in capabilities) add(ControlCommandIdentifiers.LISTENING_MODE)
        if (Capability.ADAPTIVE_VOLUME in capabilities) add(ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG)
        if (Capability.CONVERSATION_AWARENESS in capabilities) add(ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG)
        if (Capability.SLEEP_DETECTION in capabilities) add(ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG)
    }
    return required.all { values[it]?.isNotEmpty() == true }
}
