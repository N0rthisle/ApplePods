package io.github.n0rthisle.applepods.data

import android.content.SharedPreferences
import io.github.n0rthisle.applepods.bluetooth.ATTHandles
import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class EarbudSettingsSnapshotStoreTest {
    private val address = "AA:BB:CC:DD:EE:01"
    private val otherAddress = "AA:BB:CC:DD:EE:02"
    private val mode = ControlCommandIdentifiers.LISTENING_MODE
    private val volume = ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG

    @Test fun restoresConfirmedSettingsThroughANewStoreAndIgnoresAddressCase() {
        val preferences = MemoryPreferences()
        EarbudSettingsSnapshotStore(preferences.instance) { 123L }
            .recordConfirmed(address.lowercase(), mode, byteArrayOf(2))

        val restored = EarbudSettingsSnapshotStore(preferences.instance).load(address)!!
        assertEquals(123L, restored.updatedAtMillis)
        assertArrayEquals(byteArrayOf(2), restored.controls[mode])
        assertNull(EarbudSettingsSnapshotStore(preferences.instance).load(otherAddress))
    }

    @Test fun partialUpdatesPreserveOtherFieldsAndDevices() {
        val preferences = MemoryPreferences()
        var time = 10L
        val store = EarbudSettingsSnapshotStore(preferences.instance) { time++ }
        store.recordConfirmed(address, mode, byteArrayOf(2))
        store.recordConfirmed(otherAddress, mode, byteArrayOf(3))
        store.recordConfirmed(address, volume, byteArrayOf(1))
        store.recordConfirmed(address, mode, byteArrayOf(4))

        assertEquals(setOf(mode, volume), store.load(address)!!.controls.keys)
        assertArrayEquals(byteArrayOf(4), store.load(address)!!.controls[mode])
        assertArrayEquals(byteArrayOf(1), store.load(address)!!.controls[volume])
        assertArrayEquals(byteArrayOf(3), store.load(otherAddress)!!.controls[mode])
        assertEquals(13L, store.load(address)!!.updatedAtMillis)
    }

    @Test fun repeatedConfirmationsDoNotRewriteDiskOrChangeTimestamp() {
        val preferences = MemoryPreferences()
        var time = 20L
        val store = EarbudSettingsSnapshotStore(preferences.instance) { time++ }
        store.recordConfirmed(address, mode, byteArrayOf(2))
        store.recordConfirmed(address, mode, byteArrayOf(2))

        assertEquals(1, preferences.applyCount)
        assertEquals(20L, store.load(address)!!.updatedAtMillis)
    }

    @Test fun doesNotShareArraysWithCallersOrSeparateLoads() {
        val store = EarbudSettingsSnapshotStore(MemoryPreferences().instance)
        val received = byteArrayOf(2)
        store.recordConfirmed(address, mode, received)
        received[0] = 4
        val restored = store.load(address)!!
        assertArrayEquals(byteArrayOf(2), restored.controls[mode])
        restored.controls[mode]!![0] = 3
        assertArrayEquals(byteArrayOf(2), store.load(address)!!.controls[mode])
    }

    @Test fun rejectsRealtimeControlsIncompleteHearingPairsAndInvalidValues() {
        val preferences = MemoryPreferences()
        val store = EarbudSettingsSnapshotStore(preferences.instance)
        for (id in listOf(ControlCommandIdentifiers.OWNS_CONNECTION,
            ControlCommandIdentifiers.HEARING_AID, ControlCommandIdentifiers.HEARING_ASSIST_CONFIG)) {
            store.recordConfirmed(address, id, byteArrayOf(1))
        }
        store.recordConfirmed(address, mode, byteArrayOf())
        store.recordConfirmed(address, mode, ByteArray(33))
        store.recordConfirmed("invalid-address", mode, byteArrayOf(2))
        store.recordConfirmed("", mode, byteArrayOf(2))
        assertEquals(0, preferences.applyCount)
        assertNull(store.load(address))
    }

    @Test fun rejectsMalformedOrUnsupportedSnapshotsWithoutDestroyingOtherDevices() {
        val preferences = MemoryPreferences()
        val store = EarbudSettingsSnapshotStore(preferences.instance)
        store.recordConfirmed(otherAddress, mode, byteArrayOf(2))
        val key = "snapshot_$address"
        for (encoded in listOf("", "2|123|0d=01", "1|-1|0d=01", "1|123|0d=0",
            "1|123|0d=GG", "1|123|GG=01", "1|123|0d=", "1|123|", "a".repeat(4097))) {
            preferences.values[key] = encoded
            assertNull("Should reject $encoded", store.load(address))
            assertArrayEquals(byteArrayOf(2), store.load(otherAddress)!!.controls[mode])
        }
        preferences.values[key] = 123
        assertNull(store.load(address))
    }

    @Test fun ignoresRealtimeFieldsEvenIfTheyWereWrittenIntoStorage() {
        val preferences = MemoryPreferences()
        val ownershipId = (ControlCommandIdentifiers.OWNS_CONNECTION.value.toInt() and 0xff)
            .toString(16).padStart(2, '0')
        preferences.values["snapshot_$address"] = "1|123|$ownershipId=01"
        assertNull(EarbudSettingsSnapshotStore(preferences.instance).load(address))
    }

    @Test fun v1ControlsAndLastMicrophoneChoiceSurviveASecondProcessUntilAReplyWins() {
        val preferences = MemoryPreferences()
        preferences.values["snapshot_$address"] = "1|123|0d=04;35=01"
        val store = EarbudSettingsSnapshotStore(preferences.instance)
        val mic = ControlCommandIdentifiers.MIC_MODE
        store.recordMicrophoneChoice(address, 2)
        store.recordMicrophoneChoice(address, 3)
        store.recordConfirmed(address, mic, byteArrayOf(-1))
        val next = EarbudSettingsSnapshotStore(preferences.instance)
        assertArrayEquals(byteArrayOf(2), next.load(address)!!.controls[mic])
        next.recordConfirmed(address, mic, byteArrayOf(0))
        assertArrayEquals(byteArrayOf(0), store.load(address)!!.controls[mic])
        assertArrayEquals(byteArrayOf(4), store.load(address)!!.controls[mode])
    }

    @Test fun onlyCompletePairsReplaceHearingSettingsAndOtherTogglesSurvive() {
        val store = EarbudSettingsSnapshotStore(MemoryPreferences().instance)
        val aid = ControlCommandIdentifiers.HEARING_AID
        val assist = ControlCommandIdentifiers.HEARING_ASSIST_CONFIG
        val protection = ControlCommandIdentifiers.PPE_TOGGLE_CONFIG
        val swipe = ControlCommandIdentifiers.HPS_GAIN_SWIPE
        store.recordHearingPair(address, mapOf(aid to byteArrayOf(2), assist to byteArrayOf(0)))
        store.recordConfirmed(address, protection, byteArrayOf(0))
        store.recordConfirmed(address, swipe, byteArrayOf(1))
        store.recordHearingPair(address, mapOf(aid to byteArrayOf(1, 1)))
        store.recordHearingPair(address, mapOf(aid to byteArrayOf(1, 1), assist to byteArrayOf(-1)))
        val saved = store.load(address)!!.controls
        assertArrayEquals(byteArrayOf(2), saved[aid])
        assertArrayEquals(byteArrayOf(0), saved[assist])
        assertArrayEquals(byteArrayOf(0), saved[protection])
        assertArrayEquals(byteArrayOf(1), saved[swipe])
    }

    @Test fun attIsPerDeviceAndRejectsTruncationNonFiniteDataAndCorruption() {
        val prefs = MemoryPreferences()
        val store = EarbudSettingsSnapshotStore(prefs.instance)
        val aid = ATTHandles.HEARING_AID
        val transparency = ATTHandles.TRANSPARENCY
        val loud = ATTHandles.LOUD_SOUND_REDUCTION
        val data = ByteArray(104).also { it[4] = 9 }
        store.recordAtt(address, aid, data)
        data[4] = 10
        store.recordAtt(address, transparency, ByteArray(100))
        store.recordAtt(address, loud, byteArrayOf(0))
        store.recordAtt(address, loud, byteArrayOf(0))
        store.recordAtt(address, aid, ByteArray(103))
        store.recordAtt(address, transparency, ByteArray(99))
        store.recordAtt(address, aid, ByteArray(104) { -1 })
        store.recordAtt(address, loud, byteArrayOf(9))
        assertEquals(3, prefs.applyCount)
        val next = EarbudSettingsSnapshotStore(prefs.instance)
        assertTrue(next.loadAtt(otherAddress).isEmpty())
        assertNull(next.load(address))
        val saved = next.loadAtt(address.lowercase())
        assertEquals(9, saved.getValue(aid)[4].toInt())
        assertEquals(100, saved.getValue(transparency).size)
        assertArrayEquals(byteArrayOf(0), saved[loud])
        prefs.values["snapshot_${address}_att_${aid.value}"] = "zz"
        assertEquals(setOf(loud, transparency), store.loadAtt(address).keys)
    }

    private class MemoryPreferences {
        val values = mutableMapOf<String, Any>()
        var applyCount = 0
        private val updates = mutableMapOf<String, String?>()
        private val editor: SharedPreferences.Editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putString" -> {
                    updates[args[0] as String] = args[1] as String?
                    proxy
                }
                "apply" -> {
                    applyCount++
                    updates.forEach { (key, value) ->
                        if (value == null) values.remove(key) else values[key] = value
                    }
                    updates.clear()
                    null
                }
                else -> error("Unexpected editor operation: ${method.name}")
            }
        } as SharedPreferences.Editor

        val instance: SharedPreferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getString" -> (values[args[0]] ?: args[1]) as String?
                "edit" -> editor
                else -> error("Unexpected preferences operation: ${method.name}")
            }
        } as SharedPreferences
    }
}
