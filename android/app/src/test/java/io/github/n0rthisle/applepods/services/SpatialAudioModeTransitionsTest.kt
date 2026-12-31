/* Copyright (C) 2026 ApplePods contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.services

import io.github.n0rthisle.applepods.utils.SpatialAudioMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialAudioModeTransitionsTest {
    @Test
    fun `rapid selections only accept the latest platform acknowledgement`() {
        val transitions = SpatialAudioModeTransitions()
        val first = transitions.begin(SpatialAudioMode.FIXED)
        val second = transitions.begin(SpatialAudioMode.HEAD_TRACKED)
        val latest = transitions.begin(SpatialAudioMode.OFF)

        assertFalse(transitions.confirm(first))
        assertFalse(transitions.confirm(second))
        assertTrue(transitions.confirm(latest))
        assertEquals(SpatialAudioMode.OFF,
            transitions.reject(transitions.begin(SpatialAudioMode.HEAD_TRACKED)))
    }

    @Test
    fun `an obsolete failure cannot roll back a newer selection`() {
        val transitions = SpatialAudioModeTransitions()
        val previous = transitions.begin(SpatialAudioMode.FIXED)
        transitions.confirm(previous)
        val oldRequest = transitions.begin(SpatialAudioMode.HEAD_TRACKED)
        val latest = transitions.begin(SpatialAudioMode.OFF)

        assertNull(transitions.reject(oldRequest))
        assertTrue(transitions.confirm(latest))
        assertEquals(SpatialAudioMode.OFF,
            transitions.reject(transitions.begin(SpatialAudioMode.FIXED)))
    }

    @Test
    fun `failed changes roll back to the last confirmed selection`() {
        val transitions = SpatialAudioModeTransitions()
        transitions.confirm(transitions.begin(SpatialAudioMode.FIXED))

        assertEquals(SpatialAudioMode.FIXED,
            transitions.reject(transitions.begin(SpatialAudioMode.HEAD_TRACKED)))
    }

    @Test
    fun `failed rollback falls back to off without oscillating`() {
        val transitions = SpatialAudioModeTransitions()
        transitions.confirm(transitions.begin(SpatialAudioMode.FIXED))
        assertEquals(SpatialAudioMode.FIXED,
            transitions.reject(transitions.begin(SpatialAudioMode.HEAD_TRACKED)))
        assertEquals(SpatialAudioMode.OFF,
            transitions.reject(transitions.begin(SpatialAudioMode.FIXED)))
        assertEquals(SpatialAudioMode.OFF,
            transitions.reject(transitions.begin(SpatialAudioMode.OFF)))
        assertEquals(SpatialAudioMode.OFF,
            transitions.reject(transitions.begin(SpatialAudioMode.OFF)))
    }

    @Test
    fun `first platform failure has a safe off fallback`() {
        val transitions = SpatialAudioModeTransitions()
        assertEquals(SpatialAudioMode.OFF,
            transitions.reject(transitions.begin(SpatialAudioMode.HEAD_TRACKED)))
    }
}
