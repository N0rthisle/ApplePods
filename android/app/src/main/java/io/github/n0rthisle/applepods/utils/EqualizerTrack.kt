/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.roundToInt

internal const val MAX_TRACK_BYTES = 192 * 1024

internal data class EqualizerTrack(val title: String, val artist: String, val artwork: Bitmap?) {
    fun encode(): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        out.writeUTF(title.take(512))
        out.writeUTF(artist.take(512))
        if (artwork != null && !artwork.isRecycled) {
            val scale = minOf(1f, 224f / maxOf(artwork.width, artwork.height))
            val thumb = artwork.scale(
                (artwork.width * scale).roundToInt().coerceAtLeast(1),
                (artwork.height * scale).roundToInt().coerceAtLeast(1), true)
            thumb.compress(Bitmap.CompressFormat.JPEG, 88, out)
            if (thumb !== artwork) thumb.recycle()
        }
        return bytes.toByteArray()
    }

    companion object {
        fun from(metadata: MediaMetadata?): EqualizerTrack {
            val description = metadata?.description
            return EqualizerTrack(
                metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                    ?: description?.title?.toString().orEmpty(),
                metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
                    ?: description?.subtitle?.toString().orEmpty(),
                description?.iconBitmap,
            )
        }

        fun decode(bytes: ByteArray): EqualizerTrack {
            val input = DataInputStream(bytes.inputStream())
            val title = input.readUTF()
            val artist = input.readUTF()
            return EqualizerTrack(title, artist, if (input.available() == 0) null else BitmapFactory.decodeStream(input))
        }
    }
}

/** Lives only in the spectrum helper. Album art never goes to disk or through a network request. */
internal class EqualizerTrackObserver {
    private val pending = AtomicReference<ByteArray?>()
    private var controllers = emptyList<MediaController>()
    private var selected: MediaController? = null
    private lateinit var manager: MediaSessionManager

    @Volatile private var owner: Int? = null
    @Volatile private var handler: Handler? = null
    private val getUid by lazy { runCatching { MediaSession.Token::class.java.getMethod("getUid") }.getOrNull() }

    fun follow(uid: Int) {
        if (owner == uid) return
        owner = uid
        handler?.post { refresh(metadataChanged = true) }
    }

    fun takeUpdate(): ByteArray? = pending.getAndSet(null)

    @Suppress("DEPRECATION")
    fun start() {
        thread(name = "EqualizerTrack", isDaemon = true) {
            try {
                Looper.prepareMainLooper()
                val context = AvrcpVolumeRootCommand.getSystemContext()
                // app_process skips the media framework initialization normally provided by Zygote.
                val serviceType = Class.forName("android.media.MediaServiceManager")
                for (name in listOf("MediaFrameworkPlatformInitializer", "MediaFrameworkInitializer")) {
                    val initializer = Class.forName("android.media.$name")
                    if (initializer.getMethod("getMediaServiceManager").invoke(null) == null) {
                        initializer.getMethod("setMediaServiceManager", serviceType)
                            .invoke(null, serviceType.getConstructor().newInstance())
                    }
                }
                manager = context.getSystemService(MediaSessionManager::class.java)
                handler = Handler(Looper.getMainLooper())
                manager.addOnActiveSessionsChangedListener({ bind(it.orEmpty()) }, null)
                bind(manager.getActiveSessions(null))
                Looper.loop()
            } catch (error: Exception) {
                Log.w("ApplePodsSpectrum", "Media metadata unavailable", error)
            }
        }
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh(metadataChanged = true)
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onSessionDestroyed() = bind(manager.getActiveSessions(null))
    }

    private fun bind(active: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = active
        controllers.forEach { it.registerCallback(callback) }
        refresh(metadataChanged = true)
    }

    private fun refresh(metadataChanged: Boolean = false) {
        // A skip may report BUFFERING, STOPPED or an empty session list before the new title.
        // Keep listening to every active controller instead of detaching during this gap.
        // A muted video can report PLAYING above the audible music session.
        val uid = owner ?: return
        val candidates = getUid?.let { method ->
            controllers.filter { method.invoke(it.sessionToken) == uid }
        } ?: controllers
        val next = candidates.singleOrNull()
            ?: candidates.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: candidates.firstOrNull { it.sessionToken == selected?.sessionToken }
            ?: candidates.firstOrNull()
        val changed = next?.sessionToken != selected?.sessionToken
        selected = next
        if (next == null) {
            if (changed) pending.set(EqualizerTrack.from(null).encode())
            return
        }
        if (!changed && !metadataChanged) return
        val track = EqualizerTrack.from(next.metadata)
        if (track.title.isBlank() && track.artwork == null && track.artist.isBlank()) return
        val update = track.encode()
        if (update.size <= MAX_TRACK_BYTES) pending.set(update)
    }
}
