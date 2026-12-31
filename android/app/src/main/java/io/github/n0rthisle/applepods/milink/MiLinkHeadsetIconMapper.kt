/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.milink

import io.github.n0rthisle.applepods.data.MaxVariant

/**
 * Maps an AirPods model number (with a name fallback before device info arrives) to MiLink's
 * built-in AirPods drawable resource names so Control Center icons match the actual earbuds
 * without altering runtime capability IDs.
 */
internal enum class MiLinkAirPodsIconFamily(val drawableNames: List<String>) {
    PRO(listOf("circulate_airpods_pro_headset_icon", "circulate_airpods_headset_icon")),
    MAX(listOf("circulate_airpods_headphones_headset_icon", "circulate_airpods_headset_icon")),
    STANDARD(listOf("circulate_airpods_headset_icon")),
}

internal object MiLinkHeadsetIconMapper {
    private val PRO_MODEL_NUMBERS = setOf(
        "A2083", "A2084", "A2190", // AirPods Pro 1
        "A2698", "A2699", "A2931", "A2700", // AirPods Pro 2 (Lightning)
        "A3047", "A3048", "A3049", "A2968", // AirPods Pro 2 (USB-C)
        "A3063", "A3064", "A3065", // AirPods Pro 3
    )

    private val MAX_MODEL_NUMBERS = MaxVariant.entries.map { it.number }.toSet()

    private val STANDARD_MODEL_NUMBERS = setOf(
        "A1523", "A1722", // AirPods 1
        "A2031", "A2032", // AirPods 2
        "A2564", "A2565", // AirPods 3
        "A3050", "A3053", "A3054", // AirPods 4
        "A3055", "A3056", "A3057", // AirPods 4 (ANC)
        "A3531", "A3532", "A3533", // AirPods 5
        "A3439", "A3440", "A3441", // AirPods 5 (Wireless)
    )

    private val PRO_WORD = Regex("(?i)(?:^|[^a-z])pro(?:[^a-z]|$)")
    private val MAX_WORD = Regex("(?i)(?:^|[^a-z])max(?:[^a-z]|$)")

    fun resolveFamily(modelNumber: String?, deviceName: String? = null): MiLinkAirPodsIconFamily {
        val normalizedModel = modelNumber?.trim()?.uppercase().orEmpty()
        if (normalizedModel.isNotEmpty()) {
            when (normalizedModel) {
                in PRO_MODEL_NUMBERS -> return MiLinkAirPodsIconFamily.PRO
                in MAX_MODEL_NUMBERS -> return MiLinkAirPodsIconFamily.MAX
                in STANDARD_MODEL_NUMBERS -> return MiLinkAirPodsIconFamily.STANDARD
            }
        }
        val normalizedName = deviceName?.trim().orEmpty()
        if (normalizedName.isNotEmpty()) {
            if (MAX_WORD.containsMatchIn(normalizedName)) return MiLinkAirPodsIconFamily.MAX
            if (PRO_WORD.containsMatchIn(normalizedName)) return MiLinkAirPodsIconFamily.PRO
        }
        return MiLinkAirPodsIconFamily.STANDARD
    }

    fun drawableCandidates(modelNumber: String?, deviceName: String? = null): List<String> =
        resolveFamily(modelNumber, deviceName).drawableNames
}
