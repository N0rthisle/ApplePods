/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.services

/** Tracks evidence about which host is using the AirPods media route in an AACP session. */
internal class SmartRoutingPlayback {
    enum class Source { IDLE, LOCAL_MEDIA, LOCAL_OTHER, PEER }

    private enum class Handoff { LOCAL, YIELDING, PEER_PLAYING }

    @Volatile private var source: Source? = null
    @Volatile private var handoff = Handoff.LOCAL

    val yieldedToPeer: Boolean get() = handoff != Handoff.LOCAL
    val canClaimFromA2dp: Boolean get() = !yieldedToPeer && source != Source.PEER

    // AACP may identify the phone as the media source well before Android delivers PLAYING.
    fun canAwaitLocalVolume(musicActive: Boolean, announcing: Boolean): Boolean =
        source == Source.LOCAL_MEDIA && !yieldedToPeer && musicActive && !announcing

    fun yieldToPeer(): Boolean {
        if (yieldedToPeer) return false
        handoff = if (source == Source.PEER) Handoff.PEER_PLAYING else Handoff.YIELDING
        return true
    }

    fun onLocalTakeoverRequested() {
        handoff = Handoff.LOCAL
    }

    fun updateSource(next: Source): Boolean {
        if (source == next) return false
        source = next
        if (handoff == Handoff.YIELDING && next == Source.PEER) {
            handoff = Handoff.PEER_PLAYING
        } else if (handoff == Handoff.PEER_PLAYING && next == Source.LOCAL_MEDIA) {
            handoff = Handoff.LOCAL
        }
        return true
    }

    fun isStreaming(a2dpPlaying: Boolean, musicActive: Boolean, isAirPodsRoute: () -> Boolean): Boolean =
        !yieldedToPeer && a2dpPlaying && musicActive &&
            (source == Source.LOCAL_MEDIA || (source == null && isAirPodsRoute()))

    fun reset() {
        source = null
        handoff = Handoff.LOCAL
    }
}
