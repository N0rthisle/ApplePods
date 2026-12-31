/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.Visualizer
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal const val SPECTRUM_BARS = 66
private const val SESSION_GAP_MS = 500L

// Players may briefly stop and replace their AudioTrack without changing the audio session.
@OptIn(FlowPreview::class)
internal fun Flow<Boolean>.stableSpectrumPlayback(): Flow<Boolean> =
    debounce { playing -> if (playing) 0L else SESSION_GAP_MS }.distinctUntilChanged()

internal class SpectrumSessionGate {
    private var missingSince: Long? = null

    fun resolve(current: Int, player: SpectrumPlayer?, now: Long): Int {
        if (player != null || current == 0) {
            missingSince = null
            return player?.session ?: 0
        }
        val start = missingSince ?: now.also { missingSince = it }
        return if (now - start < SESSION_GAP_MS) current else 0
    }
}

/** Visualizer packs DC and Nyquist into the first pair. Remaining pairs are signed real/imaginary bins. */
internal class SpectrumBands(size: Int) {
    private val edges = IntArray(SPECTRUM_BARS + 1) { index ->
        // Keep individual bass bins, progressively group more bins in the treble.
        val fraction = index.toDouble() / SPECTRUM_BARS
        (1 + (size / 2 - 1) * (32.0.pow(fraction) - 1) / 31).roundToInt()
    }
    private val levels = FloatArray(SPECTRUM_BARS)

    fun update(fft: ByteArray): FloatArray {
        for (i in levels.indices) {
            var peak = 0
            val start = edges[i].coerceAtMost(fft.size / 2 - 1)
            for (bin in start until maxOf(start + 1, edges[i + 1])) {
                val re = fft[2 * bin].toInt()
                val im = fft[2 * bin + 1].toInt()
                peak = maxOf(peak, re * re + im * im)
            }
            val amplitude = (ln(1f + sqrt(peak.toFloat())) / ln(129f)).coerceAtMost(1f)
            val speed = if (amplitude > levels[i]) 0.8f else 0.32f
            levels[i] += (amplitude - levels[i]) * speed
        }
        return levels.copyOf()
    }
}

private const val FRAME_REQUEST = 1
private const val TRACK_REQUEST = 2
private const val FRAME_HEADER = 0x45514654 // EQFT

internal class SpectrumFrame {
    private val buffer = ByteBuffer.allocate(Int.SIZE_BYTES + SPECTRUM_BARS)

    fun encode(levels: FloatArray): ByteArray {
        buffer.clear()
        buffer.putInt(FRAME_HEADER)
        for (level in levels) buffer.put((level * 255).roundToInt().toByte())
        return buffer.array()
    }

    fun read(input: DataInputStream): FloatArray? {
        if (input.readInt() != FRAME_HEADER) return null
        return FloatArray(SPECTRUM_BARS) { input.readUnsignedByte() / 255f }
    }
}

internal data class SpectrumPlayer(
    val session: Int,
    val active: Boolean,
    val usage: Int,
    val content: Int,
    val uid: Int,
)

internal fun selectSpectrumSession(players: List<SpectrumPlayer>, current: Int): SpectrumPlayer? =
    players.asSequence()
        .filter { it.active && it.session > 0 && isTakeoverMedia(it.usage, it.content) }
        .maxWithOrNull(compareBy<SpectrumPlayer>(
            { it.content == AudioAttributes.CONTENT_TYPE_MUSIC },
            { it.session == current },
        ))

/** Run inside app_process only. Normal application playback callbacks hide audio session IDs. */
private class PlaybackSessions {
    private val service = AudioManager::class.java.getDeclaredMethod("getService").apply {
        isAccessible = true
    }.invoke(null)
    private val configurations = Class.forName("android.media.IAudioService")
        .getMethod("getActivePlaybackConfigurations")
    private val active = AudioPlaybackConfiguration::class.java.getMethod("isActive")
    private val session = AudioPlaybackConfiguration::class.java.getMethod("getSessionId")

    private val uid = AudioPlaybackConfiguration::class.java.getMethod("getClientUid")

    fun select(current: Int): SpectrumPlayer? {
        val players = (configurations.invoke(service) as List<*>).filterIsInstance<AudioPlaybackConfiguration>()
        return selectSpectrumSession(players.map { player ->
            val attributes = player.audioAttributes
            SpectrumPlayer(session.invoke(player) as Int, active.invoke(player) as Boolean,
                attributes.usage, attributes.contentType, uid.invoke(player) as Int)
        }, current)
    }
}

private class SessionSpectrum(private val visualizer: Visualizer) : AutoCloseable {
    private val fft = ByteArray(visualizer.captureSize)
    private val bands = SpectrumBands(fft.size)

    fun read(): FloatArray {
        check(visualizer.getFft(fft) == Visualizer.SUCCESS)
        return bands.update(fft)
    }

    override fun close() = visualizer.release()

    companion object {
        fun open(session: Int): SessionSpectrum {
            require(session > 0)
            val visualizer = Visualizer(session)
            try {
                if (!visualizer.enabled) {
                    check(visualizer.setCaptureSize(Visualizer.getCaptureSizeRange().last()) == Visualizer.SUCCESS)
                    check(visualizer.setEnabled(true) == Visualizer.SUCCESS)
                }
                return SessionSpectrum(visualizer)
            } catch (error: Exception) {
                visualizer.release()
                throw error
            }
        }
    }
}

/** Only display levels and optional track updates cross the private pipe, never waveform samples. */
internal object SpectrumRootCommand {
    private const val TAG = "ApplePodsSpectrum"

    @JvmStatic
    fun main(args: Array<String>) {
        if (Process.myUid() != 0 || args.isNotEmpty()) return
        val input = System.`in`
        val request = input.read()
        if (request != FRAME_REQUEST && request != TRACK_REQUEST) return
        val tracks = if (request == TRACK_REQUEST) EqualizerTrackObserver().apply { start() } else null
        val output = DataOutputStream(FileOutputStream(FileDescriptor.out))
        val frame = SpectrumFrame()
        val silence = FloatArray(SPECTRUM_BARS)
        var current = 0
        var checkAt = 0L
        var capture: SessionSpectrum? = null
        try {
            val sessions = PlaybackSessions()
            val gate = SpectrumSessionGate()
            var active = false
            do {
                val now = SystemClock.elapsedRealtime()
                if (now >= checkAt) {
                    val player = sessions.select(current)
                    active = player != null
                    checkAt = now + if (active) 500 else 100
                    val next = gate.resolve(current, player, now)
                    if (player != null) tracks?.follow(player.uid)
                    if (next != current) {
                        capture?.close()
                        capture = null
                        current = next
                        if (next > 0) {
                            try {
                                capture = SessionSpectrum.open(next)
                                Log.i(TAG, "Attached to media session $next")
                            } catch (error: RuntimeException) {
                                Log.w(TAG, "Cannot attach to media session $next", error)
                            }
                        }
                    }
                }
                val levels = try {
                    if (active) capture?.read() ?: silence else silence
                } catch (error: RuntimeException) {
                    Log.w(TAG, "Lost media session $current", error)
                    capture?.close()
                    capture = null
                    current = 0
                    checkAt = now + 1000
                    silence
                }
                output.write(frame.encode(levels))
                if (tracks != null) {
                    val update = tracks.takeUpdate()
                    output.writeInt(update?.size ?: 0)
                    if (update != null) output.write(update)
                }
            } while (input.read() == request)
        } catch (error: ReflectiveOperationException) {
            Log.w(TAG, "Cannot query active media sessions", error)
        } finally {
            capture?.close()
        }
    }
}

internal data class SpectrumSample(val levels: FloatArray, val track: EqualizerTrack?)

internal fun outputSpectrum(apkPath: String, includeTrack: Boolean) = flow<SpectrumSample?> {
    if (RootAccessState.status.value != RootAccess.GRANTED) return@flow
    val command = rootApkCommand(apkPath, SpectrumRootCommand::class.java)
    val helper = ProcessBuilder("su", "-c", command).redirectError(File("/dev/null")).start()
    try {
        val input = DataInputStream(helper.inputStream)
        val requests = helper.outputStream
        val frame = SpectrumFrame()
        var startupFrames = 3
        while (currentCoroutineContext().isActive && helper.isAlive) {
            requests.write(if (includeTrack) TRACK_REQUEST else FRAME_REQUEST)
            requests.flush()
            // Read the initial FFT and metadata as soon as the helper has them.
            if (startupFrames > 0) startupFrames-- else delay(40)
            // Bound startup and stalled reads, including ROMs that reject the output effect.
            val ready = withTimeoutOrNull(2500) {
                val headerSize = Int.SIZE_BYTES + SPECTRUM_BARS + if (includeTrack) Int.SIZE_BYTES else 0
                while (input.available() < headerSize && helper.isAlive) delay(10)
                helper.isAlive
            }
            if (ready != true) break
            val levels = frame.read(input) ?: break
            val length = if (includeTrack) input.readInt() else 0
            if (length !in 0..MAX_TRACK_BYTES) break
            val track = if (length > 0) {
                // Drain progressively so a thumbnail larger than the pipe buffer cannot block the writer.
                val bytes = ByteArray(length)
                val complete = withTimeoutOrNull(2500) {
                    var offset = 0
                    while (offset < length && helper.isAlive) {
                        val count = minOf(input.available(), length - offset)
                        if (count > 0) {
                            input.readFully(bytes, offset, count)
                            offset += count
                        } else delay(5)
                    }
                    offset == length
                }
                if (complete != true) break
                EqualizerTrack.decode(bytes)
            } else null
            emit(SpectrumSample(levels, track))
            if (startupFrames > 0) delay(12)
        }
        emit(null)
    } finally {
        try {
            helper.outputStream.close()
        } catch (_: IOException) {
            // A rejected or terminated helper may already have closed its pipe.
        }
        if (!helper.waitFor(250, TimeUnit.MILLISECONDS)) helper.destroyForcibly()
        helper.inputStream.close()
    }
}.flowOn(Dispatchers.IO)
