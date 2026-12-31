/*
 * LibrePods - AirPods liberated from Apple's ecosystem
 * Copyright (C) 2025 LibrePods contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * any later version.
 */

package io.github.n0rthisle.applepods.milink

import io.github.n0rthisle.applepods.data.MaxVariant

object MiLinkAncModeMapper {
    // HyperOS renders the ANC choices in this fixed visual order:
    // 2 (left), 1 (middle), 0 (right). ApplePods repurposes them as
    // Transparency, Adaptive, and Noise Cancellation respectively.
    const val MI_LINK_NOISE_CANCELLATION = 0
    const val MI_LINK_ADAPTIVE = 1
    const val MI_LINK_TRANSPARENCY = 2
    const val MI_LINK_UNSELECTED = -1

    const val APPLEPODS_OFF = 1
    const val APPLEPODS_NOISE_CANCELLATION = 2
    const val APPLEPODS_TRANSPARENCY = 3
    const val APPLEPODS_ADAPTIVE = 4

    // The host has three fixed positions. On first-generation Max the middle position is Off.
    fun middleIsOff(number: String): Boolean = when (MaxVariant.fromNumber(number)) {
        MaxVariant.LIGHTNING, MaxVariant.USB_C -> true
        else -> false
    }

    fun displaySlot(mode: Int, number: String): Int =
        if (mode == APPLEPODS_OFF && middleIsOff(number)) APPLEPODS_ADAPTIVE else mode

    fun commandForSlot(slot: Int, number: String): Int =
        if (slot == APPLEPODS_ADAPTIVE && middleIsOff(number)) APPLEPODS_OFF else slot

    fun toMiLink(applePodsMode: Int): Int = when (applePodsMode) {
        APPLEPODS_NOISE_CANCELLATION -> MI_LINK_NOISE_CANCELLATION
        APPLEPODS_ADAPTIVE -> MI_LINK_ADAPTIVE
        APPLEPODS_TRANSPARENCY -> MI_LINK_TRANSPARENCY
        else -> MI_LINK_UNSELECTED
    }

    fun toApplePods(miLinkMode: Int): Int = when (miLinkMode) {
        MI_LINK_NOISE_CANCELLATION -> APPLEPODS_NOISE_CANCELLATION
        MI_LINK_ADAPTIVE -> APPLEPODS_ADAPTIVE
        MI_LINK_TRANSPARENCY -> APPLEPODS_TRANSPARENCY
        else -> APPLEPODS_OFF
    }

    fun isSelectableApplePodsMode(mode: Int, number: String = ""): Boolean =
        mode == APPLEPODS_TRANSPARENCY || mode == APPLEPODS_NOISE_CANCELLATION ||
            mode == commandForSlot(APPLEPODS_ADAPTIVE, number)

    /**
     * HeadSetsDetail does not pass its mode value straight through as a child index. Its presenter
     * maps mode 1 to the left item, mode 0 to the middle item, and mode 2 to the right item. Those
     * visual positions are repurposed as Transparency, Adaptive, and Noise Cancellation.
     */
    fun toDetailPresenterMode(applePodsMode: Int): Int = when (applePodsMode) {
        APPLEPODS_TRANSPARENCY -> 1
        APPLEPODS_ADAPTIVE -> 0
        APPLEPODS_NOISE_CANCELLATION -> 2
        else -> MI_LINK_UNSELECTED
    }

    /**
     * MiLink's cached mode alternates between -2 and stale valid values while the detail card is
     * rebuilt. ApplePods owns the AACP session, so its cached mode is authoritative whenever it can
     * be represented by the three visible controls. Preserve the host value only when ApplePods is
     * in a mode that this card intentionally does not expose.
     */
    fun resolveDisplayMode(reportedMiLinkMode: Int, applePodsMode: Int): Int {
        val presenterMode = toDetailPresenterMode(applePodsMode)
        return if (presenterMode in MI_LINK_NOISE_CANCELLATION..MI_LINK_TRANSPARENCY) {
            presenterMode
        } else {
            reportedMiLinkMode
        }
    }
}
