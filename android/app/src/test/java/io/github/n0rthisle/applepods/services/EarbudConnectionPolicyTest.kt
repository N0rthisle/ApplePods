/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.services

import io.github.n0rthisle.applepods.services.EarbudConnectionPolicy.AudioAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EarbudConnectionPolicyTest {
    @Test
    fun noEvidencePreservesExistingConnectionEligibility() {
        val policy = EarbudConnectionPolicy()

        assertTrue(policy.canConnectControl)
        assertTrue(policy.canConnectAudio)
    }

    @Test
    fun batteryDockingWithoutProximityBlocksAudioWithoutBlockingControl() {
        val policy = EarbudConnectionPolicy()

        assertEquals(AudioAction.DISCONNECT, policy.onBattery(4, 5))

        assertTrue(policy.canConnectControl)
        assertFalse(policy.canConnectAudio)

        assertFalse(proximity(policy, lidOpen = false).reconnectControl)
        assertFalse(policy.canConnectControl)
    }

    @Test
    fun batteryDockingAllowsControlWhenCaseIsExplicitlyOpen() {
        val policy = EarbudConnectionPolicy()
        proximity(policy, lidOpen = true)

        assertEquals(AudioAction.DISCONNECT, policy.onBattery(4, 5))

        assertTrue(policy.canConnectControl)
        assertFalse(policy.canConnectAudio)
    }

    @Test
    fun chargingOptimizedChargingAndDisconnectedCombinationsDoNotReconnectAudio() {
        for (left in listOf(1, 4, 5)) for (right in listOf(1, 4, 5)) {
            val policy = EarbudConnectionPolicy()
            proximity(policy, lidOpen = false)

            assertEquals(AudioAction.DISCONNECT, policy.onBattery(left, right))
            assertFalse(policy.canConnectAudio)
            assertEquals(left == 4 && right == 4, policy.canConnectControl)
        }
    }

    @Test
    fun oneAvailableEarbudRestoresAudioRegardlessOfOtherBatteryStatus() {
        for (other in listOf(null, 1, 2, 4, 5, 99)) {
            val policy = dockedPolicy()

            assertEquals(AudioAction.CONNECT, policy.onBattery(2, other))
            assertTrue(policy.canConnectAudio)
            assertTrue(policy.canConnectControl)

            policy.onBattery(5, 5)
            assertEquals(AudioAction.CONNECT, policy.onBattery(other, 2))
            assertTrue(policy.canConnectAudio)
            assertTrue(policy.canConnectControl)
        }
    }

    @Test
    fun wearingEitherEarbudKeepsConnectionsAvailableEvenWithClosedCase() {
        for ((left, right) in listOf(true to false, false to true, true to true)) {
            val policy = dockedPolicy()

            val action = proximity(policy, lidOpen = false, leftInEar = left, rightInEar = right,
                leftCharging = true, rightCharging = true, leftBattery = 80, rightBattery = 80)

            assertTrue(action.reconnectControl)
            assertEquals(AudioAction.NONE, action.audioAction)
            assertTrue(policy.canConnectControl)
            assertTrue(policy.canConnectAudio)
        }
    }

    @Test
    fun closedCaseWithoutEarbudEvidenceCannotBlockControl() {
        val policy = EarbudConnectionPolicy()

        proximity(policy, lidOpen = false)

        assertTrue(policy.canConnectControl)
        assertTrue(proximity(policy, lidOpen = true).reconnectControl)
    }

    @Test
    fun freshDockingEvidenceRevokesAnEarlierConnectionDecision() {
        val policy = EarbudConnectionPolicy()
        proximity(policy, lidOpen = true, leftInEar = true)
        assertTrue(policy.canConnectControl)

        proximity(policy, lidOpen = false, leftCharging = true, rightCharging = true,
            leftBattery = 100, rightBattery = 0)

        assertFalse(policy.canConnectControl)
        assertFalse(policy.canConnectAudio)
    }

    @Test
    fun openingCaseAllowsControlWhileDockedEarbudsStillBlockAudio() {
        val policy = dockedPolicy()

        val action = proximity(policy, lidOpen = true, leftCharging = true, rightCharging = true,
            leftBattery = 100, rightBattery = 100)

        assertTrue(action.reconnectControl)
        assertEquals(AudioAction.DISCONNECT, action.audioAction)
        assertTrue(policy.canConnectControl)
        assertFalse(policy.canConnectAudio)
        assertFalse(proximity(policy, lidOpen = true, leftCharging = true,
            rightCharging = true, leftBattery = 100, rightBattery = 100).reconnectControl)

        assertEquals(AudioAction.CONNECT, policy.onBattery(2, 5))
        assertTrue(policy.canConnectAudio)
    }

    @Test
    fun firstReportCanAllowOpenCaseControlWithoutConnectingDockedAudio() {
        val policy = EarbudConnectionPolicy()

        val action = proximity(policy, lidOpen = true, leftCharging = true, rightCharging = true,
            leftBattery = 100, rightBattery = 100)

        assertEquals(AudioAction.DISCONNECT, action.audioAction)
        assertTrue(action.reconnectControl)
        assertTrue(policy.canConnectControl)
        assertFalse(policy.canConnectAudio)
        assertFalse(proximity(policy, lidOpen = true, leftCharging = true,
            rightCharging = true, leftBattery = 100, rightBattery = 100).reconnectControl)
    }

    @Test
    fun confirmedDockingRequestsDisconnectAfterIncompleteBatteryAlreadyBlockedNewAudio() {
        val policy = EarbudConnectionPolicy()
        assertEquals(AudioAction.NONE, policy.onBattery(1, null))
        assertFalse(policy.canConnectAudio)
        assertTrue(policy.canConnectControl)

        val action = proximity(policy, lidOpen = false, leftCharging = true,
            rightCharging = true, leftBattery = 80, rightBattery = 80)

        assertEquals(AudioAction.DISCONNECT, action.audioAction)
        assertFalse(action.reconnectControl)
        assertFalse(policy.canConnectControl)
        assertFalse(policy.canConnectAudio)
    }

    @Test
    fun incompleteAndUnknownBatteryReportsNeverRequestAudioOrProveDocking() {
        for ((left, right) in listOf(null to null, 1 to null, null to 5, 99 to 1, 5 to 99)) {
            val policy = EarbudConnectionPolicy()
            proximity(policy, lidOpen = false)

            assertEquals(AudioAction.NONE, policy.onBattery(left, right))
            assertFalse(policy.canConnectAudio)
            assertTrue(policy.canConnectControl)
        }
    }

    @Test
    fun invalidOrMissingProximityBatteriesCannotProveDocking() {
        for ((left, right) in listOf(null to 100, 100 to null, -1 to 100, 100 to 127)) {
            val policy = EarbudConnectionPolicy()

            proximity(policy, lidOpen = false, leftCharging = true, rightCharging = true,
                leftBattery = left, rightBattery = right)

            assertTrue(policy.canConnectControl)
        }
    }

    @Test
    fun batteryDockingReportSupersedesOldWearingEvidence() {
        val policy = EarbudConnectionPolicy()
        proximity(policy, lidOpen = false, leftInEar = true)

        policy.onBattery(5, 4)

        assertFalse(policy.canConnectControl)
        assertFalse(policy.canConnectAudio)
    }

    @Test
    fun disconnectedBatteriesDoNotEraseEarlierConfirmedDocking() {
        val policy = dockedPolicy()

        policy.onBattery(4, 4)

        assertFalse(policy.canConnectControl)
        assertFalse(policy.canConnectAudio)
    }

    @Test
    fun openingAfterBatteryOnlyDockingRequestsControlRecoveryOnce() {
        val policy = EarbudConnectionPolicy()
        policy.onBattery(4, 5)

        val action = proximity(policy, lidOpen = true)

        assertTrue(action.reconnectControl)
        assertEquals(AudioAction.NONE, action.audioAction)
        assertTrue(policy.canConnectControl)
        assertFalse(policy.canConnectAudio)
        assertFalse(proximity(policy, lidOpen = true).reconnectControl)
    }

    @Test
    fun closingCaseAgainInvalidatesQueuedControlRecovery() {
        val policy = dockedPolicy()
        assertTrue(proximity(policy, lidOpen = true).reconnectControl)

        val action = proximity(policy, lidOpen = false, leftCharging = true,
            rightCharging = true, leftBattery = 80, rightBattery = 80)

        assertFalse(action.reconnectControl)
        assertFalse(policy.canConnectControl)
        assertEquals(AudioAction.DISCONNECT, action.audioAction)
    }

    @Test
    fun openingRequestsControlEvenWhenBatteryAlreadyRestoredAvailability() {
        val policy = dockedPolicy()
        assertEquals(AudioAction.CONNECT, policy.onBattery(2, 4))

        val action = proximity(policy, lidOpen = true)

        assertTrue(action.reconnectControl)
        assertTrue(policy.canConnectControl)
        assertTrue(policy.canConnectAudio)
    }

    @Test
    fun coldStartupAndSubsequentOpeningEdgesEachRequestControlOnce() {
        val policy = EarbudConnectionPolicy()
        assertTrue(policy.canConnectControl)

        val firstOpening = proximity(policy, lidOpen = true)
        assertTrue(firstOpening.reconnectControl)
        assertEquals(AudioAction.NONE, firstOpening.audioAction)
        assertFalse(proximity(policy, lidOpen = true).reconnectControl)

        assertFalse(proximity(policy, lidOpen = false).reconnectControl)
        assertTrue(policy.canConnectControl)
        assertTrue(proximity(policy, lidOpen = true).reconnectControl)
        assertFalse(proximity(policy, lidOpen = true).reconnectControl)
    }

    private fun dockedPolicy() = EarbudConnectionPolicy().also {
        proximity(it, lidOpen = false, leftCharging = true, rightCharging = true,
            leftBattery = 80, rightBattery = 80)
    }

    private fun proximity(
        policy: EarbudConnectionPolicy,
        lidOpen: Boolean,
        leftInEar: Boolean = false,
        rightInEar: Boolean = false,
        leftCharging: Boolean = false,
        rightCharging: Boolean = false,
        leftBattery: Int? = null,
        rightBattery: Int? = null
    ) = policy.onProximity(lidOpen, leftInEar, rightInEar, leftCharging, rightCharging,
        leftBattery, rightBattery)
}
