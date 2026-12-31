/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.bluetooth

/** Orders verified observations by their capture time since boot, across private addresses. */
internal class BleObservationOrder {
    private var latestAcceptedTimestampNanos = 0L

    fun <T> newestFirst(observations: List<T>, captureTimeNanos: (T) -> Long): List<T> =
        observations.sortedByDescending(captureTimeNanos)

    @Synchronized
    fun isNewer(captureTimeNanos: Long): Boolean =
        captureTimeNanos > latestAcceptedTimestampNanos

    /** Call only after identity verification and protocol decoding succeed. */
    @Synchronized
    fun acceptVerified(captureTimeNanos: Long): Boolean {
        if (captureTimeNanos <= latestAcceptedTimestampNanos) return false
        latestAcceptedTimestampNanos = captureTimeNanos
        return true
    }
}
