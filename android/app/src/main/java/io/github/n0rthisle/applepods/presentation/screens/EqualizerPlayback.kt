/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.n0rthisle.applepods.services.NotificationAnnouncementService
import io.github.n0rthisle.applepods.utils.EqualizerTrack
import io.github.n0rthisle.applepods.utils.isTakeoverMedia
import io.github.n0rthisle.applepods.utils.outputSpectrum
import io.github.n0rthisle.applepods.utils.stableSpectrumPlayback
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest

/** Created for the visible equalizer only. Playback controls also work without notification access. */
internal class EqualizerPlayback(context: Context) {
    private val apkPath = context.applicationInfo.sourceDir
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val listener = ComponentName(context, NotificationAnnouncementService::class.java)
    private var controllers = emptyList<MediaController>()
    private var selected: MediaController? = null
    private var listening = false
    private var localMediaActive = false
    var hasAccess by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var track by mutableStateOf(EqualizerTrack.from(null))
        private set

    val spectrum = mutableStateOf<FloatArray?>(null)

    suspend fun observeSpectrum() {
        snapshotFlow { playing }.stableSpectrumPlayback().collectLatest { active ->
            if (!active) return@collectLatest
            outputSpectrum(apkPath, includeTrack = !hasAccess)
                .catch { emit(null) }
                .collect { sample ->
                    if (playing) spectrum.value = sample?.levels
                    if (!hasAccess && sample?.track != null) track = sample.track
                }
        }
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onSessionDestroyed() = reload()
    }
    private val sessionListener = MediaSessionManager.OnActiveSessionsChangedListener {
        if (listening) bind(it.orEmpty())
    }
    private val audioCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
            if (!listening) return
            localMediaActive = configs.hasMedia()
            refresh()
        }
    }

    private fun List<AudioPlaybackConfiguration>.hasMedia() = any {
        isTakeoverMedia(it.audioAttributes.usage, it.audioAttributes.contentType)
    }

    fun start() {
        listening = true
        audio.registerAudioPlaybackCallback(audioCallback, null)
        localMediaActive = audio.activePlaybackConfigurations.hasMedia()
        hasAccess = notifications.isNotificationListenerAccessGranted(listener)
        if (hasAccess) {
            try {
                sessions.addOnActiveSessionsChangedListener(sessionListener, listener)
            } catch (_: SecurityException) {
                hasAccess = false
            }
        }
        reload()
    }

    fun stop() {
        listening = false
        spectrum.value = null
        track = EqualizerTrack.from(null)
        localMediaActive = false
        audio.unregisterAudioPlaybackCallback(audioCallback)
        sessions.removeOnActiveSessionsChangedListener(sessionListener)
        bind(emptyList())
    }

    private fun reload() {
        if (!listening) return
        val active = try {
            if (hasAccess) sessions.getActiveSessions(listener) else emptyList()
        } catch (_: SecurityException) {
            hasAccess = false
            emptyList()
        }
        bind(active)
    }

    private fun bind(active: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = active
        controllers.forEach { it.registerCallback(callback) }
        refresh()
    }

    private fun refresh() {
        val current = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val fallback = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED }
        // The global isMusicActive flag can still be true after the player reports a pause.
        selected = current ?: fallback ?: controllers.firstOrNull()
        playing = current != null || localMediaActive
        if (!playing) spectrum.value = null
        if (hasAccess && listening) track = EqualizerTrack.from(selected?.metadata)
    }

    fun toggle() {
        val controller = selected
        if (controller != null) {
            if (playing) controller.transportControls.pause() else controller.transportControls.play()
        } else {
            val key = if (playing) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
    }
}
