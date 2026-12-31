/*
 * LibrePods - AirPods liberated from Apple's ecosystem
 * Copyright (C) 2025 LibrePods contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package io.github.n0rthisle.applepods.milink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiLinkSpatialAudioAvailabilityTest {
    @Test
    fun `shows panel only when every required capability is available`() {
        assertTrue(
            MiLinkSpatialAudioAvailability.isPanelAvailable(
                capabilityChecked = true,
                spatializerAvailable = true,
                helperAvailable = true,
                error = null,
            ),
        )
    }

    @Test
    fun `hides entire panel when any requirement is missing`() {
        assertFalse(MiLinkSpatialAudioAvailability.isPanelAvailable(false, true, true, null))
        assertFalse(MiLinkSpatialAudioAvailability.isPanelAvailable(true, false, true, null))
        assertFalse(MiLinkSpatialAudioAvailability.isPanelAvailable(true, true, false, null))
        assertFalse(MiLinkSpatialAudioAvailability.isPanelAvailable(true, true, true, "failed"))
    }

    @Test
    fun `enabled panel keeps all three selectable modes including Off`() {
        for (mode in 0..2) {
            assertEquals(mode, MiLinkSpatialAudioAvailability.panelMode(true, true, true, mode))
        }
    }

    @Test
    fun `disabled or stale state cannot expose the panel even with a saved mode`() {
        for (mode in 0..2) {
            assertEquals(-1, MiLinkSpatialAudioAvailability.panelMode(true, true, false, mode))
            assertEquals(-1, MiLinkSpatialAudioAvailability.panelMode(false, true, true, mode))
            assertEquals(-1, MiLinkSpatialAudioAvailability.panelMode(true, false, true, mode))
        }
    }
}
