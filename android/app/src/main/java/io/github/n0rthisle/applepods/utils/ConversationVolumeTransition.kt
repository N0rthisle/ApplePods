/* Copyright (C) 2026 ApplePods contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import kotlin.math.abs
import kotlin.math.roundToInt

/** Accessed under MediaController's monitor, including scheduled volume writes. */
internal class ConversationVolumeTransition {
    data class Ramp(
        val generation: Long,
        val from: Int,
        val to: Int,
        val startedAt: Long,
    ) {
        val durationMs = (abs(to - from) * 50L).coerceAtMost(1_000L)

        fun isFinished(now: Long): Boolean = now - startedAt >= durationMs

        fun volumeAt(now: Long): Int {
            if (durationMs == 0L) return to
            val progress = (now - startedAt).coerceIn(0L, durationMs).toDouble() / durationMs
            return (from + (to - from) * progress).roundToInt()
        }
    }

    var originalVolume: Int? = null
        private set
    var speaking = false
        private set
    private var generation = 0L
    private var current: Ramp? = null

    fun start(volume: Int, maxVolume: Int, percent: Int, relative: Boolean, now: Long): Ramp? {
        if (speaking) return null
        speaking = true
        // A new utterance can interrupt restoration. Keep the pre-conversation volume.
        val original = originalVolume ?: volume.also { originalVolume = it }
        val target = ((if (relative) original else maxVolume) * percent.coerceIn(0, 100) / 100)
            .coerceAtMost(original).coerceIn(0, maxVolume)
        return begin(volume, target, now)
    }

    fun stop(volume: Int, maxVolume: Int, now: Long): Ramp? {
        val original = originalVolume ?: return null
        if (!speaking && current != null) return null
        speaking = false
        return begin(volume, original.coerceIn(0, maxVolume), now)
    }

    fun isCurrent(ramp: Ramp): Boolean = current == ramp

    fun complete(ramp: Ramp) {
        if (!isCurrent(ramp)) return
        current = null
        if (!speaking) originalVolume = null
    }

    fun failed(ramp: Ramp) {
        if (isCurrent(ramp)) current = null
    }

    private fun begin(from: Int, to: Int, now: Long): Ramp =
        Ramp(++generation, from, to, now).also { current = it }
}
