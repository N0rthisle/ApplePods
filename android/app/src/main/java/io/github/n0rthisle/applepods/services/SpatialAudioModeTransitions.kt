/* Copyright (C) 2026 ApplePods contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.services

import io.github.n0rthisle.applepods.utils.SpatialAudioMode

/** Main-thread bookkeeping for optimistic selections and their platform acknowledgements. */
internal class SpatialAudioModeTransitions {
    data class Request(val generation: Long, val selection: SpatialAudioMode)

    private var generation = 0L
    private var confirmedSelection = SpatialAudioMode.OFF

    fun begin(selection: SpatialAudioMode): Request = Request(++generation, selection)

    fun isCurrent(request: Request): Boolean = request.generation == generation

    fun confirm(request: Request): Boolean {
        if (!isCurrent(request)) return false
        confirmedSelection = request.selection
        return true
    }

    fun reject(request: Request): SpatialAudioMode? {
        if (!isCurrent(request)) return null
        // A previously working mode can fail after Root/system state changes. Invalidating
        // it here prevents rollback attempts from oscillating between that mode and OFF.
        if (confirmedSelection == request.selection) confirmedSelection = SpatialAudioMode.OFF
        return confirmedSelection
    }
}
