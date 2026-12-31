package io.github.n0rthisle.applepods.utils

import android.media.AudioAttributes

/** Classify the public (possibly anonymized) attributes supplied to AudioPlaybackCallback. */
internal fun isTakeoverMedia(usage: Int, contentType: Int): Boolean = when (usage) {
    AudioAttributes.USAGE_MEDIA -> contentType == AudioAttributes.CONTENT_TYPE_UNKNOWN ||
        contentType == AudioAttributes.CONTENT_TYPE_MUSIC ||
        contentType == AudioAttributes.CONTENT_TYPE_MOVIE ||
        contentType == AudioAttributes.CONTENT_TYPE_SPEECH
    AudioAttributes.USAGE_UNKNOWN -> contentType == AudioAttributes.CONTENT_TYPE_MUSIC ||
        contentType == AudioAttributes.CONTENT_TYPE_MOVIE
    else -> false
}

/** Consume each playback start once, including starts suppressed by a handoff or a media key. */
internal class MediaTakeoverTrigger {
    private var playing = false

    fun update(active: Boolean, hasMedia: Boolean, suppressed: Boolean): Boolean {
        if (!active) {
            playing = false
            return false
        }
        // Empty callbacks can precede the actual player attributes or follow an active player.
        if (!hasMedia || playing) return false
        playing = true
        return !suppressed
    }
}
