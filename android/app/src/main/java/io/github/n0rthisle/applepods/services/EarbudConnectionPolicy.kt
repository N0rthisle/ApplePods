/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.services

import io.github.n0rthisle.applepods.data.BatteryStatus

/** Keeps control discovery separate from audio availability using confirmed earbud evidence. */
internal class EarbudConnectionPolicy {
    enum class AudioAction { CONNECT, DISCONNECT, NONE }
    data class ProximityAction(val audioAction: AudioAction, val reconnectControl: Boolean)

    private var lidOpen: Boolean? = null
    private var budsInCase = false
    private var wearing = false
    private var audioAllowed = true

    val canConnectControl: Boolean
        @Synchronized get() = !(lidOpen == false && budsInCase && !wearing)

    val canConnectAudio: Boolean
        @Synchronized get() = audioAllowed

    // Charging an over-ear headset is not evidence that earbuds are inside a closed case.
    @Synchronized
    fun onHeadphones() {
        lidOpen = null
        budsInCase = false
        wearing = false
        audioAllowed = true
    }

    @Synchronized
    fun onBattery(leftStatus: Int?, rightStatus: Int?): AudioAction {
        if (leftStatus == BatteryStatus.NOT_CHARGING || rightStatus == BatteryStatus.NOT_CHARGING) {
            budsInCase = false
            wearing = false
            audioAllowed = true
            return AudioAction.CONNECT
        }

        audioAllowed = false
        if (isUnavailable(leftStatus) && isUnavailable(rightStatus)) {
            wearing = false
            if (isCharging(leftStatus) || isCharging(rightStatus)) budsInCase = true
            return AudioAction.DISCONNECT
        }
        // An incomplete report blocks new audio requests without disconnecting an existing route.
        return AudioAction.NONE
    }

    /** Only call for a parsed proximity report, never for an inferred scan timeout. */
    @Synchronized
    fun onProximity(
        lidOpen: Boolean,
        leftInEar: Boolean,
        rightInEar: Boolean,
        leftCharging: Boolean,
        rightCharging: Boolean,
        leftBattery: Int?,
        rightBattery: Int?
    ): ProximityAction {
        val controlWasAllowed = canConnectControl
        val caseOpened = lidOpen && this.lidOpen != true
        this.lidOpen = lidOpen
        wearing = leftInEar || rightInEar
        val audioAction = if (wearing) {
            budsInCase = false
            audioAllowed = true
            AudioAction.NONE
        } else {
            val bothCharging = leftCharging && rightCharging &&
                leftBattery != null && leftBattery in 0..100 &&
                rightBattery != null && rightBattery in 0..100
            if (bothCharging) {
                audioAllowed = false
                if (!lidOpen) budsInCase = true
                AudioAction.DISCONNECT
            } else {
                AudioAction.NONE
            }
        }
        return ProximityAction(audioAction, caseOpened || (!controlWasAllowed && canConnectControl))
    }

    private fun isCharging(status: Int?) =
        status == BatteryStatus.CHARGING || status == BatteryStatus.OPTIMIZED_CHARGING

    private fun isUnavailable(status: Int?) = isCharging(status) || status == BatteryStatus.DISCONNECTED
}
