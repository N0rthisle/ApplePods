package io.github.n0rthisle.applepods.utils

import android.media.AudioAttributes.*
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTakeoverTriggerTest {
    @Test fun unknownContentOnMediaStreamTriggersOnlyOncePerStart() {
        val trigger = MediaTakeoverTrigger()
        val media = isTakeoverMedia(USAGE_MEDIA, CONTENT_TYPE_UNKNOWN)
        assertTrue(trigger.update(true, media, false))
        assertFalse(trigger.update(true, media, false))
        assertFalse(trigger.update(true, false, false))
        assertFalse(trigger.update(true, media, false))
        assertFalse(trigger.update(false, false, false))
        assertTrue(trigger.update(true, media, false))
    }

    @Test fun emptyOrEarlyCallbacksDoNotConsumeTheStart() {
        val trigger = MediaTakeoverTrigger()
        assertFalse(trigger.update(true, false, false))
        assertTrue(trigger.update(true, true, false))
        assertFalse(trigger.update(false, true, false))
        assertTrue(trigger.update(true, true, false))
    }

    @Test fun delayedCallbackAfterHandoffCannotReclaimExistingPlayback() {
        val trigger = MediaTakeoverTrigger()
        assertFalse(trigger.update(true, true, true))
        assertFalse(trigger.update(true, true, false))
        assertFalse(trigger.update(false, false, true))
        assertTrue(trigger.update(true, true, false))
    }

    @Test fun excludeAlertsCallsAndSoundEffects() {
        for (usage in listOf(USAGE_ALARM, USAGE_NOTIFICATION, USAGE_NOTIFICATION_RINGTONE,
                USAGE_VOICE_COMMUNICATION, USAGE_ASSISTANCE_SONIFICATION)) {
            assertFalse(isTakeoverMedia(usage, CONTENT_TYPE_UNKNOWN))
            assertFalse(isTakeoverMedia(usage, CONTENT_TYPE_MUSIC))
        }
        assertFalse(isTakeoverMedia(USAGE_MEDIA, CONTENT_TYPE_SONIFICATION))
        assertFalse(isTakeoverMedia(USAGE_UNKNOWN, CONTENT_TYPE_UNKNOWN))
        assertTrue(isTakeoverMedia(USAGE_MEDIA, CONTENT_TYPE_MUSIC))
        assertTrue(isTakeoverMedia(USAGE_MEDIA, CONTENT_TYPE_MOVIE))
        assertTrue(isTakeoverMedia(USAGE_UNKNOWN, CONTENT_TYPE_MUSIC))
    }
}
