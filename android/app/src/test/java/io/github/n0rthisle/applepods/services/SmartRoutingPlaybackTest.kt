package io.github.n0rthisle.applepods.services

import io.github.n0rthisle.applepods.services.SmartRoutingPlayback.Source
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRoutingPlaybackTest {
    @Test
    fun lateAndroidPlaybackCallbacksStayIdleAfterYielding() {
        val playback = SmartRoutingPlayback()
        playback.updateSource(Source.LOCAL_MEDIA)
        assertTrue(playback.isStreaming(a2dpPlaying = true, musicActive = true) { true })

        assertTrue(playback.yieldToPeer())
        assertFalse(playback.yieldToPeer())
        playback.updateSource(Source.IDLE)
        playback.updateSource(Source.LOCAL_MEDIA)

        assertFalse(playback.canClaimFromA2dp)
        assertFalse(playback.isStreaming(a2dpPlaying = true, musicActive = true) { true })
    }

    @Test
    fun confirmedReturnFromPeerLetsAndroidPlayAgain() {
        val playback = SmartRoutingPlayback()
        playback.updateSource(Source.LOCAL_MEDIA)
        playback.yieldToPeer()
        playback.updateSource(Source.PEER)
        playback.updateSource(Source.IDLE)
        assertFalse(playback.canClaimFromA2dp)
        assertFalse(playback.isStreaming(a2dpPlaying = true, musicActive = true) { true })

        playback.updateSource(Source.LOCAL_MEDIA)

        assertTrue(playback.canClaimFromA2dp)
        assertTrue(playback.isStreaming(a2dpPlaying = true, musicActive = true) { true })
    }

    @Test
    fun androidCanRequestTakeoverAfterYieldingButReportsIdleUntilPlaybackMoves() {
        val playback = SmartRoutingPlayback()
        playback.updateSource(Source.PEER)
        playback.yieldToPeer()

        playback.onLocalTakeoverRequested()

        assertFalse(playback.yieldedToPeer)
        assertFalse(playback.canClaimFromA2dp)
        assertFalse(playback.isStreaming(a2dpPlaying = true, musicActive = true) { true })
        playback.updateSource(Source.LOCAL_MEDIA)
        assertTrue(playback.isStreaming(a2dpPlaying = true, musicActive = true) { true })
    }

    @Test
    fun pausedAirPodsOrAnotherRouteCannotAdvertiseStreaming() {
        val playback = SmartRoutingPlayback()
        assertFalse(playback.isStreaming(a2dpPlaying = true, musicActive = true) { false })
        assertTrue(playback.isStreaming(a2dpPlaying = true, musicActive = true) { true })
        playback.updateSource(Source.LOCAL_MEDIA)
        assertFalse(playback.isStreaming(a2dpPlaying = false, musicActive = true) { true })
        assertFalse(playback.isStreaming(a2dpPlaying = true, musicActive = false) { true })
        playback.updateSource(Source.IDLE)
        assertFalse(playback.isStreaming(a2dpPlaying = true, musicActive = true) { true })
    }

    @Test
    fun localMediaReturnCanArmVolumeBeforeA2dpBroadcastWithoutReclaimingPlayback() {
        val playback = SmartRoutingPlayback()
        playback.updateSource(Source.PEER)
        playback.yieldToPeer()
        assertFalse(playback.canAwaitLocalVolume(musicActive = true, announcing = false))
        playback.updateSource(Source.IDLE)
        assertFalse(playback.canAwaitLocalVolume(musicActive = true, announcing = false))
        playback.updateSource(Source.LOCAL_MEDIA)
        assertTrue(playback.canAwaitLocalVolume(musicActive = true, announcing = false))
        assertFalse(playback.isStreaming(a2dpPlaying = false, musicActive = true) { true })
        assertFalse(playback.canAwaitLocalVolume(musicActive = false, announcing = false))
        assertFalse(playback.canAwaitLocalVolume(musicActive = true, announcing = true))
    }

    @Test
    fun delayedSourceAndCallsCannotArmMediaVolume() {
        val playback = SmartRoutingPlayback()
        playback.updateSource(Source.LOCAL_OTHER)
        assertFalse(playback.canAwaitLocalVolume(true, false))
        playback.yieldToPeer()
        playback.updateSource(Source.LOCAL_MEDIA)
        assertFalse(playback.canAwaitLocalVolume(true, false))
        playback.reset()
        assertFalse(playback.canAwaitLocalVolume(true, false))
    }

    @Test
    fun newSessionDoesNotInheritThePreviousHandoff() {
        val playback = SmartRoutingPlayback()
        playback.updateSource(Source.PEER)
        playback.yieldToPeer()

        playback.reset()

        assertTrue(playback.canClaimFromA2dp)
        assertTrue(playback.isStreaming(a2dpPlaying = true, musicActive = true) { true })
    }
}
