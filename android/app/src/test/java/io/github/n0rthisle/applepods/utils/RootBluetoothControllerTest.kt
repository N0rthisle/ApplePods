package io.github.n0rthisle.applepods.utils

import android.bluetooth.BluetoothProfile.STATE_CONNECTED
import android.bluetooth.BluetoothProfile.STATE_CONNECTING
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootBluetoothControllerTest {
    @Test fun matchingBatteryAndIconBytesSkipTheWrite() {
        for (text in listOf("80", "false", "android.resource://io.github.n0rthisle.applepods/drawable/airpods_pro_3_left")) {
            assertTrue(ensureMetadataValue(text.toByteArray(), { text.toByteArray() }) {
                error("unchanged metadata was written again")
            })
        }
    }

    @Test fun changedValueIsWrittenEvenIfTheGetterIsUnavailable() {
        var writes = 0
        val expected = "79".toByteArray()
        assertTrue(ensureMetadataValue(expected, { "80".toByteArray() }) { writes++; true })
        assertTrue(ensureMetadataValue(expected, { throw NoSuchMethodException() }) { writes++; true })
        assertEquals(2, writes)
    }

    @Test fun falseResultRequiresMatchingReadback() {
        val expected = "79".toByteArray()
        var stored = "80".toByteArray()
        assertTrue(ensureMetadataValue(expected, { stored }) {
            stored = expected.copyOf()
            false
        })
        assertFalse(ensureMetadataValue(expected, { "78".toByteArray() }) { false })
        assertFalse(ensureMetadataValue(expected, { null }) { false })
    }

    @Test fun releaseAndReacquireOnlyAppManagedProfiles() {
        assertEquals(ProfileAction.FORBID, profileAction(AudioRequest.RELEASE, 100, false, STATE_CONNECTED))
        assertEquals(ProfileAction.ALLOW, profileAction(AudioRequest.CONNECT, 0, true, STATE_DISCONNECTED))
        assertEquals(ProfileAction.NONE, profileAction(AudioRequest.CONNECT, 0, false, STATE_DISCONNECTED))
        assertEquals(ProfileAction.NONE, profileAction(AudioRequest.RELEASE, 0, true, STATE_DISCONNECTED))
    }

    @Test fun avoidReconnectingConnectedOrPendingLinks() {
        assertEquals(ProfileAction.CONNECT, profileAction(AudioRequest.CONNECT, 100, false, STATE_DISCONNECTED))
        for (state in listOf(STATE_CONNECTED, STATE_CONNECTING)) {
            assertEquals(ProfileAction.NONE, profileAction(AudioRequest.CONNECT, 100, false, state))
            assertEquals(ProfileAction.DISCONNECT, profileAction(AudioRequest.DISCONNECT, 100, false, state))
        }
    }

    @Test fun statusAndManualDisconnectDoNotSetPolicy() {
        for (policy in listOf(-1, 0, 100)) {
            assertEquals(ProfileAction.NONE, profileAction(AudioRequest.STATUS, policy, true, STATE_CONNECTED))
            assertEquals(ProfileAction.NONE, profileAction(AudioRequest.DISCONNECT, policy, true, STATE_DISCONNECTED))
            assertEquals(ProfileAction.DISCONNECT, profileAction(AudioRequest.DISCONNECT, policy, true, STATE_CONNECTED))
        }
    }

    @Test fun batteryMetadataMatchesAndroidComponentOrderAndChargingState() {
        val fields = batteryMetadata(listOf(
            Battery(BatteryComponent.CASE, 100, BatteryStatus.OPTIMIZED_CHARGING),
            Battery(BatteryComponent.RIGHT, 82, BatteryStatus.CHARGING),
            Battery(BatteryComponent.LEFT, 0, BatteryStatus.NOT_CHARGING),
        ))
        assertEquals(mapOf(10 to "0", 11 to "82", 12 to "100", 13 to "false", 14 to "true", 15 to "true"), fields)
    }

    @Test fun invalidOrDisconnectedSamplesAreNotZeroPercent() {
        assertTrue(batteryMetadata(listOf(
            Battery(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED),
            Battery(BatteryComponent.RIGHT, 255, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.CASE, -1, BatteryStatus.CHARGING),
        )).isEmpty())
    }

    @Test fun probeUsesInstalledApkAndEscapesShellArguments() {
        val probe = headTrackerCommand("/data/app/it's here/base.apk", "--probe")
        assertTrue(probe.startsWith("CLASSPATH='/data/app/it'\\''s here/base.apk' exec /system/bin/app_process "))
        assertTrue(probe.endsWith("HeadTrackerRootCommand '--probe'"))
        assertFalse(probe.contains("/data/adb/"))
        assertFalse(probe.contains("/data/local/tmp"))
    }
}
