/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import android.media.AudioAttributes.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SpectrumSessionTest {
    private val media = SpectrumPlayer(51, true, USAGE_MEDIA, CONTENT_TYPE_UNKNOWN, 12345)

    @Test fun followsActiveMediaWithoutAttachingToTheOutputMix() {
        val ignored = listOf(
            media.copy(session = 0),
            media.copy(session = 12, active = false),
            media.copy(session = 14, usage = USAGE_VOICE_COMMUNICATION, content = CONTENT_TYPE_SPEECH),
            media.copy(session = 17, usage = USAGE_NOTIFICATION, content = CONTENT_TYPE_MUSIC),
        )
        assertNull(selectSpectrumSession(ignored, 12))
        assertEquals(media, selectSpectrumSession(ignored + media, 12))
        val next = media.copy(session = 82)
        assertEquals(next, selectSpectrumSession(listOf(media.copy(active = false), next), 51))
    }

    @Test fun followsTheAudibleOwnerWhenAnotherPlayerIsMuted() {
        val mutedVideo = media.copy(session = 70, uid = 67890, active = false)
        val players = listOf(mutedVideo, media)
        assertEquals(12345, selectSpectrumSession(players, 70)?.uid)
    }

    @Test fun prefersMusicAndKeepsCurrentSessionDuringOverlap() {
        val music = media.copy(session = 45, content = CONTENT_TYPE_MUSIC)
        assertEquals(music, selectSpectrumSession(listOf(media, music), 51))
        assertEquals(music, selectSpectrumSession(listOf(music.copy(session = 70), music), 45))
        assertNull(selectSpectrumSession(emptyList(), 45))
    }

    @Test fun rapidTrackReplacementKeepsTheHelperRunning() = runBlocking {
        val events = flow {
            emit(true)
            emit(false)
            delay(95)
            emit(true)
            emit(false)
        }.stableSpectrumPlayback().toList()
        assertEquals(listOf(true, false), events)
    }

    @Test fun missingSessionOnlyRetainsTheEffectDuringAShortGap() {
        val gate = SpectrumSessionGate()
        assertEquals(0, gate.resolve(0, null, 0))
        assertEquals(51, gate.resolve(0, media, 10))
        assertEquals(51, gate.resolve(51, null, 100))
        assertEquals(51, gate.resolve(51, media, 195))
        assertEquals(51, gate.resolve(51, null, 900))
        assertEquals(51, gate.resolve(51, null, 1399))
        assertEquals(0, gate.resolve(51, null, 1400))
    }

    @Test fun positiveReplacementSessionWinsImmediately() {
        val gate = SpectrumSessionGate()
        assertEquals(51, gate.resolve(51, null, 100))
        assertEquals(82, gate.resolve(51, media.copy(session = 82), 110))
    }
}
