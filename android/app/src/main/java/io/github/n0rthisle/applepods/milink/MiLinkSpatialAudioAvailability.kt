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

/** The MiLink row is all-or-nothing because it always exposes head tracking. */
object MiLinkSpatialAudioAvailability {
    fun isPanelAvailable(
        capabilityChecked: Boolean,
        spatializerAvailable: Boolean,
        helperAvailable: Boolean,
        error: String?,
    ): Boolean = capabilityChecked && spatializerAvailable && helperAvailable && error == null

    /** MiLink distinguishes hidden (-1) from the selectable Off mode (0). */
    fun panelMode(live: Boolean, connected: Boolean, available: Boolean, mode: Int): Int =
        if (live && connected && available && MiLinkSpatialAudioModeMapper.isSelectableApplePodsMode(mode)) {
            mode
        } else {
            -1
        }
}
