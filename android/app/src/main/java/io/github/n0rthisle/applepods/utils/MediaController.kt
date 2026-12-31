/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

@file:OptIn(ExperimentalEncodingApi::class)

package io.github.n0rthisle.applepods.utils

import android.content.SharedPreferences
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.annotation.RequiresApi
import io.github.n0rthisle.applepods.notifications.NotificationAnnouncementPlayback
import io.github.n0rthisle.applepods.services.ServiceManager
import kotlin.io.encoding.ExperimentalEncodingApi

object MediaController {
    internal const val DEFAULT_CONVERSATION_VOLUME_PERCENT = 43

    private val conversationVolume = ConversationVolumeTransition()
    private var volumeTransitionRunnable: Runnable? = null
    private lateinit var volumeTransitionWakeLock: PowerManager.WakeLock
    private lateinit var audioManager: AudioManager
    var iPausedTheMedia = false
    var userPlayedTheMedia = false
    private lateinit var sharedPreferences: SharedPreferences
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var preferenceChangeListener: SharedPreferences.OnSharedPreferenceChangeListener

    @Volatile var pausedWhileTakingOver = false
        private set
    @Volatile private var pausedForOtherDevice = false

    private var lastSelfActionAt: Long = 0L
    private const val SELF_ACTION_IGNORE_MS = 800L
    private const val PLAYBACK_DEBOUNCE_MS = 300L
    private const val SMART_ROUTING_REPORT_DELAY_MS = 400L
    private var lastPlaybackCallbackAt: Long = 0L
    private var lastKnownIsMusicActive: Boolean? = null
    private val mediaTakeover = MediaTakeoverTrigger()
    private val reportSmartRoutingPlayback = Runnable {
        if (pausedWhileTakingOver || NotificationAnnouncementPlayback.isActive()) return@Runnable
        val isPlaying = getMusicActive()
        if (!isPlaying) lastKnownIsMusicActive = false
        // Some players publish their attributes before isMusicActive, or in a later callback.
        val configs = if (isPlaying) audioManager.activePlaybackConfigurations else emptyList()
        checkMediaStart(isPlaying, configs, SystemClock.uptimeMillis())
        ServiceManager.getService()?.reportSmartRoutingPlayback()
    }

    private const val PAUSED_FOR_OTHER_DEVICE_CLEAR_MS = 500L
    private val clearPausedForOtherDeviceRunnable = Runnable {
        pausedForOtherDevice = false
        Log.d("MediaController", "Cleared pausedForOtherDevice after timeout, resuming normal playback monitoring")
    }

    private var relativeVolume: Boolean = false
    private var conversationalAwarenessVolume: Int = DEFAULT_CONVERSATION_VOLUME_PERCENT
    private var conversationalAwarenessPauseMusic: Boolean = false

    @Volatile private var recentlyLostOwnership = false
    private val clearOwnershipLoss = Runnable { recentlyLostOwnership = false }

    private var lastPlayWithReplay: Boolean = false
    private var lastPlayTime: Long = 0L

    fun initialize(
        audioManager: AudioManager,
        sharedPreferences: SharedPreferences,
        powerManager: PowerManager,
    ) {
        if (this::audioManager.isInitialized) {
            return
        }
        this.audioManager = audioManager
        this.sharedPreferences = sharedPreferences
        volumeTransitionWakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, "ApplePods:ConversationVolume"
        ).apply { setReferenceCounted(false) }
        Log.d("MediaController", "Initializing MediaController")
        relativeVolume = sharedPreferences.getBoolean("relative_conversational_awareness_volume", false)
        conversationalAwarenessVolume = sharedPreferences.getInt(
            "conversational_awareness_volume", DEFAULT_CONVERSATION_VOLUME_PERCENT
        )
        conversationalAwarenessPauseMusic = sharedPreferences.getBoolean("conversational_awareness_pause_music", false)

        preferenceChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "relative_conversational_awareness_volume" -> {
                    relativeVolume = sharedPreferences.getBoolean("relative_conversational_awareness_volume", false)
                }
                "conversational_awareness_volume" -> {
                    conversationalAwarenessVolume = sharedPreferences.getInt(
                        key, DEFAULT_CONVERSATION_VOLUME_PERCENT
                    )
                }
                "conversational_awareness_pause_music" -> {
                    conversationalAwarenessPauseMusic = sharedPreferences.getBoolean("conversational_awareness_pause_music", false)
                }
            }
        }

        sharedPreferences.registerOnSharedPreferenceChangeListener(preferenceChangeListener)

        audioManager.registerAudioPlaybackCallback(cb, null)
    }

    private fun checkMediaStart(active: Boolean, configs: List<AudioPlaybackConfiguration>?, now: Long) {
        val hasMedia = configs?.any {
            val attributes = it.audioAttributes
            isTakeoverMedia(attributes.usage, attributes.contentType)
        } == true
        val suppressed = pausedWhileTakingOver || recentlyLostOwnership ||
            now - lastSelfActionAt < SELF_ACTION_IGNORE_MS || NotificationAnnouncementPlayback.isActive()
        if (!mediaTakeover.update(active, hasMedia, suppressed)) return
        if (pausedForOtherDevice) {
            handler.removeCallbacks(clearPausedForOtherDeviceRunnable)
            pausedForOtherDevice = false
            userPlayedTheMedia = true
        }
        Log.i("MediaController", "Local media started, requesting Smart Routing takeover")
        ServiceManager.getService()?.takeOver("music")
    }

    val cb = object : AudioManager.AudioPlaybackCallback() {
        @RequiresApi(Build.VERSION_CODES.R)
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            super.onPlaybackConfigChanged(configs)
            val now = SystemClock.uptimeMillis()
            val isActive = audioManager.isMusicActive
            Log.d("MediaController", "Playback config changed, iPausedTheMedia: $iPausedTheMedia, isActive: $isActive, pausedForOtherDevice: $pausedForOtherDevice, lastKnownIsMusicActive: $lastKnownIsMusicActive")

            // Detect the media edge before debouncing UI and auto-play bookkeeping. An empty
            // callback followed by a real player within the same 300 ms burst is common.
            checkMediaStart(isActive, configs, now)
            if (NotificationAnnouncementPlayback.isActive()) {
                lastKnownIsMusicActive = isActive
                lastPlaybackCallbackAt = now
                return
            }

            // A callback can arrive before Android updates isMusicActive, including after a pause.
            scheduleSmartRoutingPlaybackReport()

            if (isActive && lastKnownIsMusicActive != true) {
                ServiceManager.getService()?.onLocalMediaPlaybackStarting()
            }

            if (!isActive && lastPlayWithReplay && now - lastPlayTime < 2500L) {
                Log.d("MediaController", "Music paused shortly after play with replay; retrying play")
                lastPlayWithReplay = false
                sendPlay()
                lastKnownIsMusicActive = true
                return
            }

            if (now - lastPlaybackCallbackAt < PLAYBACK_DEBOUNCE_MS) {
                Log.d("MediaController", "Ignoring playback callback due to debounce (${now - lastPlaybackCallbackAt}ms)")
                lastPlaybackCallbackAt = now
                return
            }
            lastPlaybackCallbackAt = now

            if (now - lastSelfActionAt < SELF_ACTION_IGNORE_MS) {
                Log.d("MediaController", "Ignoring playback callback because it's likely caused by our own action (${now - lastSelfActionAt}ms since last self-action)")
                lastKnownIsMusicActive = isActive
                return
            }

            if (pausedForOtherDevice) {
                handler.removeCallbacks(clearPausedForOtherDeviceRunnable)
                handler.postDelayed(clearPausedForOtherDeviceRunnable, PAUSED_FOR_OTHER_DEVICE_CLEAR_MS)
                lastKnownIsMusicActive = isActive
                return
            }

            if (configs != null && !iPausedTheMedia) {
                Log.d("MediaController", "User changed media state themselves; will wait for ear detection pause before auto-play")
                handler.postDelayed({
                    userPlayedTheMedia = audioManager.isMusicActive
                    if (audioManager.isMusicActive) {
                        pausedForOtherDevice = false
                    }
                }, 7)
            }

            lastKnownIsMusicActive = isActive
        }
    }

    private fun scheduleSmartRoutingPlaybackReport() {
        handler.removeCallbacks(reportSmartRoutingPlayback)
        handler.postDelayed(reportSmartRoutingPlayback, SMART_ROUTING_REPORT_DELAY_MS)
    }

    @Synchronized
    fun getMusicActive(): Boolean {
        return ::audioManager.isInitialized && audioManager.isMusicActive
    }

    @Synchronized
    fun sendPlayPause() {
        if (audioManager.isMusicActive) {
            Log.d("MediaController", "Sending pause because music is active")
            sendPause()
        } else {
            Log.d("MediaController", "Sending play because music is not active")
            sendPlay()
        }
    }

    @Synchronized
    fun sendPreviousTrack() {
        Log.d("MediaController", "Sending previous track")
        audioManager.dispatchMediaKeyEvent(
            KeyEvent(
                KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS
            )
        )
        audioManager.dispatchMediaKeyEvent(
            KeyEvent(
                KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS
            )
        )
        lastSelfActionAt = SystemClock.uptimeMillis()
    }

    @Synchronized
    fun sendNextTrack() {
        Log.d("MediaController", "Sending next track")
        audioManager.dispatchMediaKeyEvent(
            KeyEvent(
                KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_MEDIA_NEXT
            )
        )
        audioManager.dispatchMediaKeyEvent(
            KeyEvent(
                KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_MEDIA_NEXT
            )
        )
        lastSelfActionAt = SystemClock.uptimeMillis()
    }

    @Synchronized
    fun sendPause(force: Boolean = false) {
        pauseActiveMedia(force)
    }

    @Synchronized
    internal fun pauseForOtherDevice(airPodsRouted: Boolean) {
        recentlyLostOwnership = true
        pausedForOtherDevice = true
        lastPlayWithReplay = false
        handler.removeCallbacks(clearOwnershipLoss)
        handler.postDelayed(clearOwnershipLoss, 3_000)
        handler.removeCallbacks(clearPausedForOtherDeviceRunnable)
        handler.removeCallbacks(reportSmartRoutingPlayback)
        if (airPodsRouted) pauseActiveMedia(force = true)
        // A later ear-detection or A2DP callback must not resume a pause caused by the handoff.
        iPausedTheMedia = false
    }

    private fun pauseActiveMedia(force: Boolean): Boolean {
        if (!getMusicActive() || (userPlayedTheMedia && !force)) return false
        iPausedTheMedia = true
        userPlayedTheMedia = false
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        lastSelfActionAt = SystemClock.uptimeMillis()
        return true
    }

    @Synchronized
    internal fun pauseForTakeover(): Boolean {
        if (pausedWhileTakingOver) return false
        pausedWhileTakingOver = pauseActiveMedia(force = true)
        return pausedWhileTakingOver
    }

    @Synchronized
    internal fun finishTakeoverPause(resumePlayback: Boolean) {
        if (!pausedWhileTakingOver) return
        pausedWhileTakingOver = false
        if (resumePlayback && !getMusicActive()) {
            sendPlay(force = true)
        } else {
            iPausedTheMedia = false
            lastKnownIsMusicActive = getMusicActive()
        }
        scheduleSmartRoutingPlaybackReport()
    }

    @Synchronized
    fun sendPlay(replayWhenPaused: Boolean = false, force: Boolean = false) {
        if (pausedWhileTakingOver) return
        Log.d("MediaController", "Sending play with iPausedTheMedia: $iPausedTheMedia, replayWhenPaused: $replayWhenPaused, force: $force")
        if (replayWhenPaused) {
            lastPlayWithReplay = true
            lastPlayTime = SystemClock.uptimeMillis()
        }
        if (iPausedTheMedia || force) { // very creative, ik. thanks.
            Log.d("MediaController", "Sending play and setting userPlayedTheMedia to false")
            userPlayedTheMedia = false
            audioManager.dispatchMediaKeyEvent(
                KeyEvent(
                    KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_MEDIA_PLAY
                )
            )
            audioManager.dispatchMediaKeyEvent(
                KeyEvent(
                    KeyEvent.ACTION_UP,
                    KeyEvent.KEYCODE_MEDIA_PLAY
                )
            )
            lastSelfActionAt = SystemClock.uptimeMillis()
        }
        if (!audioManager.isMusicActive) {
            Log.d("MediaController", "Setting iPausedTheMedia to false")
            iPausedTheMedia = false
        }
    }

    @Synchronized
    fun startSpeaking() {
        val ramp = conversationVolume.start(
            volume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC),
            maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
            percent = conversationalAwarenessVolume,
            relative = relativeVolume,
            now = SystemClock.elapsedRealtime(),
        ) ?: return
        smoothVolumeTransition(ramp)
        if (conversationalAwarenessPauseMusic) {
            sendPause(force = true)
        }
    }

    @Synchronized
    fun stopSpeaking() {
        Log.d("MediaController", "Stopping speaking, originalVolume: ${conversationVolume.originalVolume}")
        val wasSpeaking = conversationVolume.speaking
        val ramp = conversationVolume.stop(
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC),
            audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
            SystemClock.elapsedRealtime(),
        ) ?: return
        smoothVolumeTransition(ramp)
        if (wasSpeaking && conversationalAwarenessPauseMusic) {
            sendPlay()
        }
    }

    private fun smoothVolumeTransition(ramp: ConversationVolumeTransition.Ramp) {
        volumeTransitionRunnable?.let(handler::removeCallbacks)
        volumeTransitionRunnable = null
        releaseVolumeTransitionWakeLock()
        Log.d("MediaController", "Conversation volume transition ${ramp.generation}: ${ramp.from} -> ${ramp.to}")
        if (ramp.from == ramp.to) {
            conversationVolume.complete(ramp)
            return
        }

        // Protect only this <= 1s fade, never the conversation or the entire connection.
        runCatching { volumeTransitionWakeLock.acquire(5_000L) }
            .onFailure { Log.w("MediaController", "Could not keep volume transition awake", it) }
        val task = object : Runnable {
            override fun run() {
                synchronized(this@MediaController) {
                    if (!conversationVolume.isCurrent(ramp)) return
                    val now = SystemClock.elapsedRealtime()
                    try {
                        audioManager.setStreamVolume(
                            AudioManager.STREAM_MUSIC, ramp.volumeAt(now), 0
                        )
                        if (ramp.isFinished(now)) {
                            conversationVolume.complete(ramp)
                            volumeTransitionRunnable = null
                            releaseVolumeTransitionWakeLock()
                            Log.d("MediaController", "Conversation volume transition ${ramp.generation} completed at ${ramp.to}")
                        } else if (!handler.postDelayed(this, 50L)) {
                            finishVolumeTransitionImmediately(ramp)
                        }
                    } catch (error: RuntimeException) {
                        conversationVolume.failed(ramp)
                        volumeTransitionRunnable = null
                        releaseVolumeTransitionWakeLock()
                        Log.e("MediaController", "Conversation volume transition ${ramp.generation} failed", error)
                    }
                }
            }
        }
        volumeTransitionRunnable = task
        if (!handler.post(task)) finishVolumeTransitionImmediately(ramp)
    }

    private fun finishVolumeTransitionImmediately(ramp: ConversationVolumeTransition.Ramp) {
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, ramp.to, 0)
            conversationVolume.complete(ramp)
        } catch (error: RuntimeException) {
            conversationVolume.failed(ramp)
            Log.e("MediaController", "Could not finish conversation volume transition", error)
        } finally {
            volumeTransitionRunnable = null
            releaseVolumeTransitionWakeLock()
        }
    }

    private fun releaseVolumeTransitionWakeLock() {
        if (volumeTransitionWakeLock.isHeld) volumeTransitionWakeLock.release()
    }
}
