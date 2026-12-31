/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleObservationOrderTest {
    private data class Observation(
        val address: String,
        val captureNanos: Long,
        val lidOpen: Boolean,
        val verified: Boolean = true,
    )

    @Test fun newerOpenFromSameAddressIsNotSuppressedByAnOlderFirstEntry() {
        val order = BleObservationOrder()
        val latest = Observation("address-a", 200L, lidOpen = true)

        val delivered = deliver(order, listOf(
            Observation("address-a", 100L, lidOpen = false),
            latest,
        ))

        assertEquals(listOf(latest), delivered)
    }

    @Test fun olderClosedReportFromAnotherAddressCannotOverwriteNewerOpen() {
        val order = BleObservationOrder()
        val latest = Observation("address-a", 200L, lidOpen = true)

        assertEquals(listOf(latest), deliver(order, listOf(latest)))
        assertTrue(deliver(order, listOf(
            Observation("address-b", 150L, lidOpen = false),
        )).isEmpty())
    }

    @Test fun genuineNewerCloseSupersedesOpenAndCannotBeUndoneByReplay() {
        val order = BleObservationOrder()
        val opened = Observation("address-a", 200L, lidOpen = true)
        val closed = Observation("address-b", 300L, lidOpen = false)

        assertEquals(listOf(opened), deliver(order, listOf(opened)))
        assertEquals(listOf(closed), deliver(order, listOf(closed)))
        assertTrue(deliver(order, listOf(opened)).isEmpty())
    }

    @Test fun newestVerifiedReportInBatchControlsStateRegardlessOfListOrder() {
        val latest = Observation("address-b", 300L, lidOpen = false)
        val older = Observation("address-a", 200L, lidOpen = true)

        for (batch in listOf(listOf(latest, older), listOf(older, latest))) {
            assertEquals(listOf(latest), deliver(BleObservationOrder(), batch))
        }
    }

    @Test fun unverifiedNewestReportDoesNotSuppressAnOlderVerifiedReport() {
        val order = BleObservationOrder()
        val verified = Observation("address-a", 200L, lidOpen = true)

        assertEquals(listOf(verified), deliver(order, listOf(
            Observation("unverified", 500L, lidOpen = false, verified = false),
            verified,
        )))
        assertTrue(order.acceptVerified(300L))
    }

    @Test fun laterDeliveryKeepsCaptureHistoryAndAcceptsOnlyNewerObservations() {
        val order = BleObservationOrder()

        assertTrue(order.acceptVerified(200L))
        assertFalse(order.acceptVerified(100L))
        assertFalse(order.acceptVerified(200L))
        assertTrue(order.acceptVerified(201L))
    }

    @Test fun checkingAnUndecodableNewerReportDoesNotConsumeItsCaptureTime() {
        val order = BleObservationOrder()

        assertTrue(order.isNewer(500L))
        assertTrue(order.acceptVerified(200L))
        assertFalse(order.isNewer(100L))
        assertTrue(order.isNewer(300L))
    }

    @Test fun zeroAndNegativeCaptureTimesCannotAdvanceTheObservationHistory() {
        val order = BleObservationOrder()

        assertFalse(order.acceptVerified(0L))
        assertFalse(order.acceptVerified(-1L))
        assertTrue(order.acceptVerified(1L))
    }

    private fun deliver(order: BleObservationOrder, batch: List<Observation>): List<Observation> =
        order.newestFirst(batch) { it.captureNanos }.filter {
            it.verified && order.acceptVerified(it.captureNanos)
        }
}
