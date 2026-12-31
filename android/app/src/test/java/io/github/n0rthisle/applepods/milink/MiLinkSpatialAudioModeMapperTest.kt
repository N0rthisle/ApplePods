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

class MiLinkSpatialAudioModeMapperTest {
    @Test
    fun `maps all ApplePods modes to the Xiaomi MiLink card`() {
        assertEquals(0, MiLinkSpatialAudioModeMapper.toMiLink(0))
        assertEquals(1, MiLinkSpatialAudioModeMapper.toMiLink(1))
        assertEquals(11, MiLinkSpatialAudioModeMapper.toMiLink(2))
    }

    @Test
    fun `accepts both HyperOS head tracking values`() {
        assertEquals(0, MiLinkSpatialAudioModeMapper.toApplePods(0))
        assertEquals(1, MiLinkSpatialAudioModeMapper.toApplePods(1))
        assertEquals(2, MiLinkSpatialAudioModeMapper.toApplePods(9))
        assertEquals(2, MiLinkSpatialAudioModeMapper.toApplePods(11))
    }

    @Test
    fun `rejects out of range ApplePods modes`() {
        assertTrue(MiLinkSpatialAudioModeMapper.isSelectableApplePodsMode(0))
        assertTrue(MiLinkSpatialAudioModeMapper.isSelectableApplePodsMode(2))
        assertFalse(MiLinkSpatialAudioModeMapper.isSelectableApplePodsMode(-1))
        assertFalse(MiLinkSpatialAudioModeMapper.isSelectableApplePodsMode(3))
    }
}
