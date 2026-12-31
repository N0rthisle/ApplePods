/* Copyright (C) 2026 ApplePods contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationVolumeTransitionTest {
    @Test
    fun `ending before ducking finishes invalidates the remaining downward steps`() {
        val state = ConversationVolumeTransition()
        val duck = state.start(12, 15, 43, relative = true, now = 0)!!
        val partiallyDucked = duck.volumeAt(150)
        val restore = state.stop(partiallyDucked, 15, now = 150)!!

        assertFalse(state.isCurrent(duck))
        assertTrue(state.isCurrent(restore))
        assertEquals(partiallyDucked, restore.from)
        assertEquals(12, restore.to)
        state.complete(duck)
        assertEquals(12, state.originalVolume)
        state.complete(restore)
        assertNull(state.originalVolume)
    }

    @Test
    fun `speaking again during recovery still restores the first original volume`() {
        val state = ConversationVolumeTransition()
        state.complete(state.start(12, 15, 50, relative = true, now = 0)!!)
        val firstRestore = state.stop(6, 15, now = 500)!!
        val secondDuck = state.start(9, 15, 50, relative = true, now = 650)!!

        assertEquals(6, secondDuck.to)
        assertFalse(state.isCurrent(firstRestore))
        state.complete(firstRestore)
        state.failed(firstRestore)
        assertEquals(12, state.originalVolume)
        assertTrue(state.isCurrent(secondDuck))
        val secondRestore = state.stop(6, 15, now = 1_000)!!
        assertEquals(12, secondRestore.to)
        state.complete(secondRestore)
        assertNull(state.originalVolume)
    }

    @Test
    fun `duplicate events cannot capture ducked volume or postpone restoration`() {
        val state = ConversationVolumeTransition()
        val duck = state.start(10, 15, 40, relative = true, now = 0)!!
        assertNull(state.start(7, 15, 40, relative = true, now = 150))
        assertTrue(state.isCurrent(duck))
        assertEquals(10, state.originalVolume)

        val restore = state.stop(4, 15, now = 300)!!
        assertNull(state.stop(6, 15, now = 400))
        assertTrue(state.isCurrent(restore))
        assertEquals(10, restore.volumeAt(600))
    }

    @Test
    fun `a delayed frame catches up to elapsed time instead of replaying every step`() {
        val state = ConversationVolumeTransition()
        state.start(15, 15, 20, relative = true, now = 0)
        val restore = state.stop(3, 15, now = 1_000)!!

        assertEquals(9, restore.volumeAt(1_300))
        assertFalse(restore.isFinished(1_300))
        assertEquals(15, restore.volumeAt(60_000))
        assertTrue(restore.isFinished(60_000))
        assertEquals(15, state.originalVolume)
    }

    @Test
    fun `a failed restore retains the original value for a later end event`() {
        val state = ConversationVolumeTransition()
        state.start(10, 15, 40, relative = true, now = 0)
        val failed = state.stop(4, 15, now = 300)!!
        state.failed(failed)
        assertEquals(10, state.originalVolume)

        val retry = state.stop(6, 15, now = 500)!!
        assertEquals(10, retry.to)
        state.complete(failed)
        assertEquals(10, state.originalVolume)
        state.complete(retry)
        assertNull(state.originalVolume)
        assertNull(state.stop(10, 15, now = 1_000))
    }

    @Test
    fun `a new conversation after completed restoration snapshots its own volume`() {
        val state = ConversationVolumeTransition()
        state.start(10, 15, 40, relative = true, now = 0)
        state.complete(state.stop(4, 15, now = 300)!!)

        assertEquals(3, state.start(8, 15, 40, relative = true, now = 1_000)!!.to)
        assertEquals(8, state.originalVolume)
        assertEquals(8, state.stop(3, 15, now = 1_500)!!.to)
    }

    @Test
    fun `absolute ducking never raises quiet audio and zero volume completes immediately`() {
        val state = ConversationVolumeTransition()
        val quiet = state.start(2, 15, 50, relative = false, now = 0)!!
        assertEquals(2, quiet.to)
        assertTrue(quiet.isFinished(0))
        state.complete(state.stop(2, 15, now = 100)!!)

        val silent = state.start(0, 15, 50, relative = true, now = 200)!!
        assertEquals(0, silent.volumeAt(200))
        assertTrue(silent.isFinished(200))
        state.complete(state.stop(0, 15, now = 300)!!)
        assertNull(state.originalVolume)
    }

    @Test
    fun `large volume ranges use a bounded fade and restoration respects a new maximum`() {
        val state = ConversationVolumeTransition()
        val duck = state.start(150, 150, 20, relative = true, now = 0)!!
        assertEquals(1_000L, duck.durationMs)
        assertEquals(30, duck.volumeAt(1_000))

        val restore = state.stop(30, 100, now = 2_000)!!
        assertEquals(100, restore.to)
        assertEquals(100, restore.volumeAt(3_000))
    }
}
