/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.presentation.viewmodel

import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot

/**
 * Tracks an optimistic home-screen listening mode switch until AirPods reports a settled mode,
 * the confirmation timeout elapses, or the active AACP session changes.
 */
internal data class PendingListeningMode(
    val requestId: Long,
    val generation: Long,
    val deviceAddress: String,
    val targetMode: Int,
    val fallbackMode: Int?,
    val deadlineMs: Long,
    val supersededModes: Set<Int> = emptySet(),
) {
    fun matchesSession(connection: AacpConnectionSnapshot): Boolean =
        connection.connected &&
            connection.generation == generation &&
            connection.deviceAddress.equals(deviceAddress, ignoreCase = true)
}

internal object ListeningModeSelection {
    const val TIMEOUT_MS = 2_500L

    fun select(
        current: PendingListeningMode?,
        requestId: Long,
        connection: AacpConnectionSnapshot,
        targetMode: Int,
        displayedMode: Int?,
        nowMs: Long,
    ): PendingListeningMode? {
        val address = connection.deviceAddress?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!connection.connected || targetMode !in 1..4) return null
        val active = current?.takeIf { it.matchesSession(connection) && nowMs < it.deadlineMs }
        val fallbackMode = active?.fallbackMode ?: displayedMode
        val superseded = if (active != null && active.targetMode != targetMode) {
            (active.supersededModes + active.targetMode) - targetMode
        } else {
            active?.supersededModes.orEmpty() - targetMode
        }
        return PendingListeningMode(
            requestId = requestId,
            generation = connection.generation,
            deviceAddress = address,
            targetMode = targetMode,
            fallbackMode = fallbackMode,
            deadlineMs = nowMs + TIMEOUT_MS,
            supersededModes = superseded,
        )
    }

    /**
     * Reconciles a confirmed listening mode report from AirPods against an in-flight selection.
     * Matching or unexpected reports settle immediately; delayed reports matching an earlier
     * superseded tap are absorbed once while still waiting for the latest tap.
     */
    fun onConfirmedReport(
        current: PendingListeningMode?,
        connection: AacpConnectionSnapshot,
        reportedMode: Int,
        nowMs: Long,
    ): PendingListeningMode? {
        val active = activeForSnapshot(current, connection, nowMs) ?: return null
        if (reportedMode == active.targetMode) return null
        if (reportedMode in active.supersededModes) {
            return active.copy(
                fallbackMode = reportedMode,
                supersededModes = active.supersededModes - reportedMode,
            )
        }
        return null
    }

    fun activeForSnapshot(
        current: PendingListeningMode?,
        connection: AacpConnectionSnapshot,
        nowMs: Long,
    ): PendingListeningMode? =
        current?.takeIf { it.matchesSession(connection) && nowMs < it.deadlineMs }
}
