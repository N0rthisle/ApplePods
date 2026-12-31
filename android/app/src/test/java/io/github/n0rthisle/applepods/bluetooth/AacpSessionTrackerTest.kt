/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.bluetooth

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class AacpSessionTrackerTest {
    @Test fun connectionSnapshotIsPublishedAfterInstallingItsOwner() {
        val tracker = AacpSessionTracker<Any>()
        val socket = Any()
        var installed: Any? = null

        val generation = tracker.install(socket, "target") { installed = socket }

        assertSame(socket, installed)
        assertEquals(AacpConnectionSnapshot(generation, true, "target"), tracker.state.value)
        assertTrue(tracker.isCurrent(socket, generation))
    }

    @Test fun snapshotReadCombinesThePublishedSessionWithItsOwner() {
        val tracker = AacpSessionTracker<Any>()
        val socket = Any()
        var owner: Any? = null
        val generation = tracker.install(socket, "target") { owner = socket }

        val (snapshot, observedOwner) = tracker.readSnapshot { it to owner }

        assertEquals(AacpConnectionSnapshot(generation, true, "target"), snapshot)
        assertSame(socket, observedOwner)
    }

    @Test fun replacementWaitsUntilTheCurrentSnapshotReadFinishes() {
        val tracker = AacpSessionTracker<Any>()
        val oldSocket = Any()
        val newSocket = Any()
        var owner: Any? = null
        val oldGeneration = tracker.install(oldSocket, "old") { owner = oldSocket }
        val attemptedReplacement = CountDownLatch(1)
        val replacement = Thread {
            attemptedReplacement.countDown()
            tracker.install(newSocket, "new") { owner = newSocket }
        }

        try {
            val (snapshot, observedOwner) = tracker.readSnapshot { current ->
                replacement.start()
                assertTrue(attemptedReplacement.await(2, TimeUnit.SECONDS))
                // Observe monitor contention instead of assuming the writer ran after a fixed delay.
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                while (replacement.state != Thread.State.BLOCKED && replacement.isAlive &&
                    System.nanoTime() < deadline
                ) {
                    Thread.yield()
                }
                assertEquals(Thread.State.BLOCKED, replacement.state)
                current to owner
            }
            replacement.join(2_000)

            assertFalse(replacement.isAlive)
            assertEquals(AacpConnectionSnapshot(oldGeneration, true, "old"), snapshot)
            assertSame(oldSocket, observedOwner)
            assertSame(newSocket, owner)
            assertEquals("new", tracker.state.value.deviceAddress)
            assertTrue(tracker.state.value.generation > oldGeneration)
        } finally {
            replacement.join(2_000)
        }
    }

    @Test fun currentSessionRetiresOnlyOnceAndKeepsItsDeviceIdentity() {
        val tracker = AacpSessionTracker<Any>()
        val socket = Any()
        val generation = tracker.install(socket, "target") {}
        var resetCount = 0

        assertTrue(tracker.retire(socket, generation) { resetCount++ })
        assertFalse(tracker.retire(socket, generation) { resetCount++ })

        assertEquals(1, resetCount)
        assertEquals(AacpConnectionSnapshot(generation, false, "target"), tracker.state.value)
    }

    @Test fun oldReaderCleanupCannotResetAReplacementSession() {
        val tracker = AacpSessionTracker<Any>()
        val oldSocket = Any()
        val newSocket = Any()
        val oldGeneration = tracker.install(oldSocket, "target") {}
        val checkedOldSession = CountDownLatch(1)
        val allowCleanup = CountDownLatch(1)
        var oldResetCount = 0
        val oldReader = Thread {
            if (tracker.isCurrent(oldSocket, oldGeneration)) {
                checkedOldSession.countDown()
                if (allowCleanup.await(2, TimeUnit.SECONDS)) {
                    tracker.retire(oldSocket, oldGeneration) { oldResetCount++ }
                }
            }
        }
        oldReader.start()
        try {
            assertTrue(checkedOldSession.await(2, TimeUnit.SECONDS))
            val generation = tracker.install(newSocket, "target") {}
            allowCleanup.countDown()
            oldReader.join(2_000)

            assertFalse(oldReader.isAlive)
            assertEquals(0, oldResetCount)
            assertEquals(AacpConnectionSnapshot(generation, true, "target"), tracker.state.value)
        } finally {
            allowCleanup.countDown()
            oldReader.join(2_000)
        }
    }

    @Test fun stalePacketsAreNotDispatchedIntoTheCurrentSession() {
        val tracker = AacpSessionTracker<Any>()
        val oldSocket = Any()
        val oldGeneration = tracker.install(oldSocket, "target") {}
        val socket = Any()
        val generation = tracker.install(socket, "target") {}
        var packetCount = 0

        assertNull(tracker.withCurrent(oldSocket, oldGeneration) { packetCount++ })
        tracker.withCurrent(socket, generation) { packetCount++ }

        assertEquals(1, packetCount)
    }

    @Test fun openingTheCaseCanInvalidateAPendingInCaseRetirement() {
        val tracker = AacpSessionTracker<Any>()
        val socket = Any()
        val generation = tracker.install(socket, "target") {}
        var reset = false

        assertFalse(tracker.retire(socket, generation, mayRetire = { false }) { reset = true })

        assertFalse(reset)
        assertTrue(tracker.state.value.connected)
    }

    @Test fun generationsAreDistinctAcrossServiceTrackerInstances() {
        val first = AacpSessionTracker<Any>()
        val second = AacpSessionTracker<Any>()

        val oldGeneration = first.install(Any(), "target") {}
        val newGeneration = second.install(Any(), "target") {}

        assertTrue(newGeneration > oldGeneration)
    }
}
