/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.services

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun runSmartRoutingTakeover(
    timeoutMillis: Long,
    mediaRouteReady: () -> Boolean,
    pausePlayback: () -> Boolean,
    finishPlayback: (resumePlayback: Boolean) -> Unit,
    connectAndRoute: suspend CoroutineScope.() -> Boolean,
): Boolean {
    // AACP can remain connected while the phone routes media to its speaker.
    val paused = !mediaRouteReady() && pausePlayback()
    var routed = false
    try {
        routed = withTimeoutOrNull(timeoutMillis, connectAndRoute) == true
        return routed
    } finally {
        if (paused) finishPlayback(routed && mediaRouteReady())
    }
}
