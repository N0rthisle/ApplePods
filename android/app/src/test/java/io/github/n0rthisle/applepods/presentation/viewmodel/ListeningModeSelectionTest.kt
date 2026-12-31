/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.presentation.viewmodel

import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.data.AirPods4ANC
import io.github.n0rthisle.applepods.data.AirPodsInstance
import io.github.n0rthisle.applepods.data.NoiseControlMode
import io.github.n0rthisle.applepods.services.CurrentSessionControls
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ListeningModeSelectionTest {
    private val listening = ControlCommandIdentifiers.LISTENING_MODE
    private val adaptive = ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG
    private val address = "AA:BB:CC:DD:EE:FF"
    private val connection = AacpConnectionSnapshot(7, true, address)

    @Test
    fun `select rejects disconnected sessions blank addresses and out of range modes`() {
        assertNull(ListeningModeSelection.select(null, 1L, connection.copy(connected = false), 2, 3, 1_000L))
        assertNull(ListeningModeSelection.select(null, 1L, connection.copy(deviceAddress = "  "), 2, 3, 1_000L))
        assertNull(ListeningModeSelection.select(null, 1L, connection, 0, 3, 1_000L))
        assertNull(ListeningModeSelection.select(null, 1L, connection, 5, 3, 1_000L))
    }

    @Test
    fun `activeForSnapshot respects deadline and session identity`() {
        val pending = checkNotNull(ListeningModeSelection.select(null, 1L, connection, 2, 3, 1_000L))
        assertEquals(1_000L + ListeningModeSelection.TIMEOUT_MS, pending.deadlineMs)

        assertNotNull(
            ListeningModeSelection.activeForSnapshot(
                pending,
                connection.copy(deviceAddress = address.lowercase()),
                3_499L,
            ),
        )
        assertNull(ListeningModeSelection.activeForSnapshot(pending, connection, 3_500L))
        assertNull(ListeningModeSelection.activeForSnapshot(pending, connection.copy(generation = 8), 1_500L))
        assertNull(ListeningModeSelection.activeForSnapshot(pending, connection.copy(connected = false), 1_500L))
        assertNull(
            ListeningModeSelection.activeForSnapshot(
                pending,
                connection.copy(deviceAddress = "11:22:33:44:55:66"),
                1_500L,
            ),
        )
    }

    @Test
    fun `matching or unexpected confirmed report settles pending selection immediately`() {
        val pending = checkNotNull(ListeningModeSelection.select(null, 1L, connection, 2, 3, 1_000L))

        assertNull(ListeningModeSelection.onConfirmedReport(pending, connection, 2, 1_200L))
        assertNull(ListeningModeSelection.onConfirmedReport(pending, connection, 3, 1_200L))
        assertNull(ListeningModeSelection.onConfirmedReport(pending, connection, 4, 1_200L))
    }

    @Test
    fun `rapid taps absorb one delayed superseded reply while preserving request id`() {
        val first = checkNotNull(ListeningModeSelection.select(null, 1L, connection, 4, 3, 1_000L))
        val second = checkNotNull(ListeningModeSelection.select(first, 2L, connection, 2, 4, 1_100L))

        assertEquals(2L, second.requestId)
        assertEquals(2, second.targetMode)
        assertEquals(3, second.fallbackMode)
        assertEquals(setOf(4), second.supersededModes)

        val afterDelayedFirst = checkNotNull(
            ListeningModeSelection.onConfirmedReport(second, connection, 4, 1_250L),
        )
        assertEquals(2L, afterDelayedFirst.requestId)
        assertEquals(2, afterDelayedFirst.targetMode)
        assertEquals(4, afterDelayedFirst.fallbackMode)
        assertEquals(emptySet<Int>(), afterDelayedFirst.supersededModes)

        // A second reply with mode 4 is no longer superseded and settles immediately to roll back.
        assertNull(ListeningModeSelection.onConfirmedReport(afterDelayedFirst, connection, 4, 1_350L))
        // A matching reply with mode 2 also settles immediately.
        assertNull(ListeningModeSelection.onConfirmedReport(afterDelayedFirst, connection, 2, 1_350L))
    }

    @Test
    fun `retapping the same pending target refreshes deadline without superseding itself`() {
        val first = checkNotNull(ListeningModeSelection.select(null, 1L, connection, 2, 3, 1_000L))
        val retapped = checkNotNull(ListeningModeSelection.select(first, 2L, connection, 2, 2, 1_500L))

        assertEquals(2L, retapped.requestId)
        assertEquals(3, retapped.fallbackMode)
        assertEquals(1_500L + ListeningModeSelection.TIMEOUT_MS, retapped.deadlineMs)
        assertEquals(emptySet<Int>(), retapped.supersededModes)
    }

    @Test
    fun `optimistic pending mode updates UI without polluting confirmed states and survives unrelated refreshes`() {
        val base = connectedModelState(confirmedMode = 3)
        val pending = checkNotNull(ListeningModeSelection.select(null, 1L, connection, 2, 3, 1_000L))

        val optimistic = base.withSessionControls(
            CurrentSessionControls(
                connection = connection,
                savedControls = mapOf(listening to byteArrayOf(3)),
                currentControls = mapOf(listening to byteArrayOf(2), adaptive to byteArrayOf(1)),
                confirmedControls = mapOf(listening to byteArrayOf(3), adaptive to byteArrayOf(1)),
            ),
            pendingListeningMode = pending,
        )

        assertEquals(2, optimistic.ancMode)
        assertArrayEquals(byteArrayOf(2), optimistic.controlStates[listening])
        assertEquals(NoiseControlMode.NOISE_CANCELLATION, optimistic.toEarbudsHomeState().noiseMode)
        assertArrayEquals(byteArrayOf(3), optimistic.confirmedControlStates[listening])
    }

    @Test
    fun `inconsistent confirmed report or timeout rollback restores authoritative mode`() {
        val pending = checkNotNull(ListeningModeSelection.select(null, 1L, connection, 2, 3, 1_000L))
        val optimistic = connectedModelState(confirmedMode = 3).withSessionControls(
            CurrentSessionControls(
                connection = connection,
                savedControls = mapOf(listening to byteArrayOf(3)),
                confirmedControls = mapOf(listening to byteArrayOf(3)),
            ),
            pendingListeningMode = pending,
        )
        assertEquals(2, optimistic.ancMode)

        // Confirmed mismatch settles pending -> rolls back immediately to reported mode 4.
        val rolledBackOnMismatch = optimistic.withSessionControls(
            CurrentSessionControls(
                connection = connection,
                savedControls = mapOf(listening to byteArrayOf(3)),
                currentControls = mapOf(listening to byteArrayOf(4)),
                confirmedControls = mapOf(listening to byteArrayOf(4)),
            ),
            pendingListeningMode = null,
            clearRetainedListeningMode = true,
        )
        assertEquals(4, rolledBackOnMismatch.ancMode)
        assertArrayEquals(byteArrayOf(4), rolledBackOnMismatch.confirmedControlStates[listening])

        // Timeout with confirmed mode 3 restores confirmed mode 3.
        val rolledBackOnTimeout = optimistic.withSessionControls(
            CurrentSessionControls(
                connection = connection,
                savedControls = mapOf(listening to byteArrayOf(1)),
                currentControls = mapOf(listening to byteArrayOf(2)),
                confirmedControls = mapOf(listening to byteArrayOf(3)),
            ),
            pendingListeningMode = null,
            clearRetainedListeningMode = true,
            revertListeningMode = 1,
        )
        assertEquals(3, rolledBackOnTimeout.ancMode)

        // Timeout without confirmed mode restores saved mode 3 over outgoing currentControls 2.
        val rolledBackToSaved = optimistic.withSessionControls(
            CurrentSessionControls(
                connection = connection,
                savedControls = mapOf(listening to byteArrayOf(3)),
                currentControls = mapOf(listening to byteArrayOf(2)),
                confirmedControls = emptyMap(),
            ),
            pendingListeningMode = null,
            clearRetainedListeningMode = true,
            revertListeningMode = 3,
        )
        assertEquals(3, rolledBackToSaved.ancMode)

        // Timeout without confirmed, saved, or fallback clears optimistic value completely.
        val rolledBackToUnknown = optimistic.withSessionControls(
            CurrentSessionControls(
                connection = connection,
                savedControls = emptyMap(),
                currentControls = mapOf(listening to byteArrayOf(2)),
                confirmedControls = emptyMap(),
            ),
            pendingListeningMode = null,
            clearRetainedListeningMode = true,
            revertListeningMode = null,
        )
        assertFalse(listening in rolledBackToUnknown.controlStates)
        assertNull(rolledBackToUnknown.toEarbudsHomeState().noiseMode)
    }

    @Test
    fun `pending listening mode from a previous session never leaks into a new session`() {
        val pending = checkNotNull(ListeningModeSelection.select(null, 1L, connection, 2, 3, 1_000L))
        val newSession = connection.copy(generation = 8)

        val next = connectedModelState(confirmedMode = 3).withSessionControls(
            CurrentSessionControls(
                connection = newSession,
                savedControls = mapOf(listening to byteArrayOf(4)),
            ),
            pendingListeningMode = pending,
        )

        assertEquals(4, next.ancMode)
        assertArrayEquals(byteArrayOf(4), next.controlStates[listening])
    }

    private fun connectedModelState(confirmedMode: Int): AirPodsUiState {
        val model = AirPods4ANC()
        return AirPodsUiState(
            isLocallyConnected = true,
            connectionGeneration = connection.generation,
            controlDeviceAddress = address,
            capabilities = model.capabilities,
            instance = AirPodsInstance("AirPods", model, "A3056", null, null, null, null, null, null),
            controlStates = mapOf(listening to byteArrayOf(confirmedMode.toByte())),
            confirmedControlStates = mapOf(listening to byteArrayOf(confirmedMode.toByte())),
            ancMode = confirmedMode,
        )
    }
}
