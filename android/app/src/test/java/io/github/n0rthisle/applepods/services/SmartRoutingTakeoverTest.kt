package io.github.n0rthisle.applepods.services

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRoutingTakeoverTest {
    @Test
    fun retainedAirPodsRouteDoesNotInterruptThePlayer() = runBlocking {
        var claimed = false
        assertTrue(runSmartRoutingTakeover(
            timeoutMillis = 5_000,
            mediaRouteReady = { true },
            pausePlayback = { error("must not pause an already routed player") },
            finishPlayback = { error("must not send a redundant play key") },
        ) {
            claimed = true
            true
        })
        assertTrue(claimed)
    }

    @Test
    fun controlSessionAloneCannotResumePlaybackOnSpeaker() = runBlocking {
        val playback = mutableListOf<String>()
        runSmartRoutingTakeover(
            timeoutMillis = 5_000,
            mediaRouteReady = { false },
            pausePlayback = { playback.add("pause") },
            finishPlayback = { playback.add(if (it) "resume" else "stop") },
        ) {
            playback.add("claimed")
            true
        }
        assertEquals(listOf("pause", "claimed", "stop"), playback)
    }

    @Test
    fun onlyResumesPlaybackAfterTheAirPodsRouteIsReady() = runBlocking {
        val routed = CompletableDeferred<Boolean>()
        val requested = CompletableDeferred<Unit>()
        val playback = mutableListOf<Boolean>()
        val attempt = launch {
            assertTrue(runSmartRoutingTakeover(5_000, { routed.isCompleted }, { true }, { playback.add(it) }) {
                requested.complete(Unit)
                routed.await()
            })
        }

        requested.await()
        assertTrue(playback.isEmpty())
        routed.complete(true)
        attempt.join()

        assertEquals(listOf(true), playback)
    }

    @Test
    fun failedRouteOrTimeoutReleasesPauseWithoutResuming() = runBlocking {
        val playback = mutableListOf<Boolean>()

        assertFalse(runSmartRoutingTakeover(5_000, { false }, { true }, { playback.add(it) }) { false })
        assertFalse(runSmartRoutingTakeover(20, { false }, { true }, { playback.add(it) }) { awaitCancellation() })

        assertEquals(listOf(false, false), playback)
    }

    @Test
    fun cancellingTakeoverReleasesPauseWithoutResuming() = runBlocking {
        val requested = CompletableDeferred<Unit>()
        val playback = mutableListOf<Boolean>()
        val attempt = launch {
            runSmartRoutingTakeover(5_000, { false }, { true }, { playback.add(it) }) {
                requested.complete(Unit)
                awaitCancellation()
            }
        }

        requested.await()
        attempt.cancelAndJoin()

        assertEquals(listOf(false), playback)
    }
}
