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

/** Converts ApplePods' three spatial-audio modes to HyperOS MiLink values. */
object MiLinkSpatialAudioModeMapper {
    const val APPLEPODS_OFF = 0
    const val APPLEPODS_FIXED = 1
    const val APPLEPODS_HEAD_TRACKED = 2

    const val MI_LINK_OFF = 0
    const val MI_LINK_FIXED = 1
    const val MI_LINK_HEAD_TRACKED_GENERIC = 9
    const val MI_LINK_HEAD_TRACKED_XIAOMI = 11

    const val DEVICE_SPATIAL_TYPE_XIAOMI = 1

    fun toMiLink(
        applePodsMode: Int,
        deviceSpatialType: Int = DEVICE_SPATIAL_TYPE_XIAOMI,
    ): Int = when (applePodsMode) {
        APPLEPODS_FIXED -> MI_LINK_FIXED
        APPLEPODS_HEAD_TRACKED -> if (deviceSpatialType == DEVICE_SPATIAL_TYPE_XIAOMI) {
            MI_LINK_HEAD_TRACKED_XIAOMI
        } else {
            MI_LINK_HEAD_TRACKED_GENERIC
        }
        else -> MI_LINK_OFF
    }

    fun toApplePods(miLinkMode: Int): Int = when (miLinkMode) {
        MI_LINK_FIXED -> APPLEPODS_FIXED
        MI_LINK_HEAD_TRACKED_GENERIC, MI_LINK_HEAD_TRACKED_XIAOMI ->
            APPLEPODS_HEAD_TRACKED
        else -> APPLEPODS_OFF
    }

    fun isSelectableApplePodsMode(mode: Int): Boolean =
        mode in APPLEPODS_OFF..APPLEPODS_HEAD_TRACKED
}
