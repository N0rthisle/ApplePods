/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.milink

import org.junit.Assert.assertEquals
import org.junit.Test

class MiLinkHeadsetIconMapperTest {
    @Test
    fun `maps all AirPods Pro model numbers to Pro drawable with standard fallback`() {
        val proModels = listOf(
            "A2083", "A2084", "A2190",
            "A2698", "A2699", "A2931", "A2700",
            "A3047", "A3048", "A3049", "A2968",
            "A3063", "A3064", "A3065",
        )
        proModels.forEach { model ->
            assertEquals(model, MiLinkAirPodsIconFamily.PRO, MiLinkHeadsetIconMapper.resolveFamily(model))
            assertEquals(
                listOf("circulate_airpods_pro_headset_icon", "circulate_airpods_headset_icon"),
                MiLinkHeadsetIconMapper.drawableCandidates(model),
            )
        }
    }

    @Test
    fun `maps AirPods Max model numbers to headphones drawable with standard fallback`() {
        listOf("A2096", "A3184", "A3454").forEach { model ->
            assertEquals(model, MiLinkAirPodsIconFamily.MAX, MiLinkHeadsetIconMapper.resolveFamily(model))
            assertEquals(
                listOf("circulate_airpods_headphones_headset_icon", "circulate_airpods_headset_icon"),
                MiLinkHeadsetIconMapper.drawableCandidates(model),
            )
        }
    }

    @Test
    fun `maps standard AirPods model numbers to standard drawable`() {
        val standardModels = listOf(
            "A1523", "A1722",
            "A2031", "A2032",
            "A2564", "A2565",
            "A3050", "A3053", "A3054",
            "A3055", "A3056", "A3057",
            "A3531", "A3532", "A3533",
            "A3439", "A3440", "A3441",
        )
        standardModels.forEach { model ->
            assertEquals(model, MiLinkAirPodsIconFamily.STANDARD, MiLinkHeadsetIconMapper.resolveFamily(model))
            assertEquals(
                listOf("circulate_airpods_headset_icon"),
                MiLinkHeadsetIconMapper.drawableCandidates(model),
            )
        }
    }

    @Test
    fun `normalizes model number casing and whitespace`() {
        assertEquals(MiLinkAirPodsIconFamily.PRO, MiLinkHeadsetIconMapper.resolveFamily(" a3065 "))
        assertEquals(MiLinkAirPodsIconFamily.MAX, MiLinkHeadsetIconMapper.resolveFamily("a2096\t"))
        assertEquals(MiLinkAirPodsIconFamily.STANDARD, MiLinkHeadsetIconMapper.resolveFamily(" a3056 "))
    }

    @Test
    fun `falls back to device name keywords when model number is blank or unknown`() {
        assertEquals(MiLinkAirPodsIconFamily.PRO, MiLinkHeadsetIconMapper.resolveFamily("", "苹果牌助听器 Pro 3"))
        assertEquals(MiLinkAirPodsIconFamily.PRO, MiLinkHeadsetIconMapper.resolveFamily(null, "AirPods Pro"))
        assertEquals(MiLinkAirPodsIconFamily.MAX, MiLinkHeadsetIconMapper.resolveFamily("UNKNOWN", "My AirPods Max"))
        assertEquals(MiLinkAirPodsIconFamily.STANDARD, MiLinkHeadsetIconMapper.resolveFamily("", "AirPods 4"))
        assertEquals(MiLinkAirPodsIconFamily.STANDARD, MiLinkHeadsetIconMapper.resolveFamily(null, null))
    }

    @Test
    fun `name fallback matches whole words only`() {
        assertEquals(MiLinkAirPodsIconFamily.STANDARD, MiLinkHeadsetIconMapper.resolveFamily("", "Promise Buds"))
        assertEquals(MiLinkAirPodsIconFamily.STANDARD, MiLinkHeadsetIconMapper.resolveFamily("", "Maximum Audio"))
    }

    @Test
    fun `authoritative model number takes precedence over custom device name`() {
        assertEquals(MiLinkAirPodsIconFamily.STANDARD, MiLinkHeadsetIconMapper.resolveFamily("A3056", "Fake Pro Max"))
        assertEquals(MiLinkAirPodsIconFamily.PRO, MiLinkHeadsetIconMapper.resolveFamily("A3065", "My AirPods"))
        assertEquals(MiLinkAirPodsIconFamily.MAX, MiLinkHeadsetIconMapper.resolveFamily("A3184", "AirPods Pro"))
    }
}
