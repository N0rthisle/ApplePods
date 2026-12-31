/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.data

import android.content.SharedPreferences
import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.ATTHandles
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

data class EarbudSettingsSnapshot(
    val updatedAtMillis: Long,
    val controls: Map<ControlCommandIdentifiers, ByteArray>,
)

/** Only display values. Never seed the protocol cache or treat a snapshot as a live reply. */
class EarbudSettingsSnapshotStore(
    private val preferences: SharedPreferences,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val snapshotCache = HashMap<String, Pair<String, EarbudSettingsSnapshot?>>()
    private val attCache = HashMap<String, Pair<String, ByteArray?>>()

    fun load(address: String): EarbudSettingsSnapshot? {
        val key = keyFor(address) ?: return null
        return synchronized(preferences) { read(key)?.copyDefensively() }
    }

    fun recordConfirmed(address: String, identifier: ControlCommandIdentifiers, value: ByteArray) {
        if (identifier in HEARING_PAIR) return
        record(address, mapOf(identifier to value))
    }

    // Some firmware does not echo MIC_MODE. A successful send is a local choice only.
    fun recordMicrophoneChoice(address: String, mode: Int) {
        if (mode in 0..2) record(address, mapOf(ControlCommandIdentifiers.MIC_MODE to byteArrayOf(mode.toByte())))
    }

    fun recordHearingPair(address: String, confirmed: Map<ControlCommandIdentifiers, ByteArray>) {
        val pair = confirmed.filterKeys { it in HEARING_PAIR }
        if (pair.size == HEARING_PAIR.size) record(address, pair)
    }

    private fun record(address: String, values: Map<ControlCommandIdentifiers, ByteArray>) {
        val key = keyFor(address) ?: return
        if (values.any { (id, value) -> !validControl(id, value) }) return
        synchronized(preferences) {
            val existing = read(key)
            if (values.all { (id, value) -> existing?.controls?.get(id).contentEquals(value) }) return
            val controls = LinkedHashMap<ControlCommandIdentifiers, ByteArray>()
            existing?.controls?.forEach { (id, value) -> controls[id] = value.copyOf() }
            values.forEach { (id, value) -> controls[id] = value.copyOf() }
            val next = EarbudSettingsSnapshot(now().coerceAtLeast(0), controls)
            val encoded = encode(next)
            preferences.edit().putString(key, encoded).apply()
            snapshotCache[key] = encoded to next
        }
    }

    // Separate keys keep existing v1 control snapshots readable and isolate damaged ATT data.
    fun recordAtt(address: String, handle: ATTHandles, value: ByteArray) {
        val key = keyFor(address) ?: return
        if (!handle.acceptsSettings(value)) return
        val storageKey = "${key}_att_${handle.value}"
        val encoded = value.joinToString("") { it.hex() }
        synchronized(preferences) {
            if (string(storageKey) != encoded) {
                preferences.edit().putString(storageKey, encoded).apply()
                attCache[storageKey] = encoded to value.copyOf()
            }
        }
    }

    fun loadAtt(address: String): Map<ATTHandles, ByteArray> {
        val key = keyFor(address) ?: return emptyMap()
        return synchronized(preferences) {
            buildMap {
                for (handle in ATTHandles.entries) {
                    val storageKey = "${key}_att_${handle.value}"
                    val hex = string(storageKey) ?: continue
                    val cached = attCache[storageKey]
                    val value = if (cached != null && cached.first == hex) {
                        cached.second
                    } else {
                        val decoded = if (hex.length in 2..1024 && hex.length % 2 == 0 && hex.all { it in HEX_DIGITS }) {
                            hex.decodeBytes().takeIf(handle::acceptsSettings)
                        } else null
                        attCache[storageKey] = hex to decoded
                        decoded
                    }
                    if (value != null) put(handle, value.copyOf())
                }
            }
        }
    }

    private fun EarbudSettingsSnapshot.copyDefensively(): EarbudSettingsSnapshot =
        copy(controls = controls.mapValues { it.value.copyOf() })

    private fun string(key: String) = try {
        preferences.getString(key, null)
    } catch (_: ClassCastException) {
        null
    }

    private fun String.decodeBytes() = ByteArray(length / 2) { index ->
        substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }

    private fun validControl(id: ControlCommandIdentifiers, value: ByteArray): Boolean =
        id in STORED_CONTROLS && value.size in 1..MAX_CONTROL_BYTES && when (id) {
            ControlCommandIdentifiers.MIC_MODE, ControlCommandIdentifiers.PPE_TOGGLE_CONFIG,
            ControlCommandIdentifiers.HPS_GAIN_SWIPE, ControlCommandIdentifiers.HEARING_ASSIST_CONFIG ->
                value[0].toInt() in 0..2
            ControlCommandIdentifiers.HEARING_AID -> value[0].toInt() in 1..2 &&
                (value.size >= 2 && value[1].toInt() in 0..2 || value[0].toInt() == 2 && value.size == 1)
            else -> true
        }

    private fun read(key: String): EarbudSettingsSnapshot? {
        val encoded = string(key) ?: return null
        val cached = snapshotCache[key]
        if (cached != null && cached.first == encoded) return cached.second
        val parsed = parse(encoded)
        snapshotCache[key] = encoded to parsed
        return parsed
    }

    private fun parse(encoded: String): EarbudSettingsSnapshot? {
        if (encoded.length > MAX_ENCODED_LENGTH) return null
        val parts = encoded.split('|')
        if (parts.size != 3 || parts[0] != SCHEMA_VERSION) return null
        val updatedAt = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val controls = linkedMapOf<ControlCommandIdentifiers, ByteArray>()
        for (entry in parts[2].split(';')) {
            val pair = entry.split('=')
            if (pair.size != 2 || pair[0].length != 2 || pair[0].any { it !in HEX_DIGITS }) return null
            val hex = pair[1]
            if (hex.length !in 2..MAX_CONTROL_BYTES * 2 || hex.length % 2 != 0 ||
                hex.any { it !in HEX_DIGITS }
            ) return null
            val id = ControlCommandIdentifiers.fromByte(pair[0].toInt(16).toByte()) ?: continue
            val value = hex.decodeBytes()
            if (validControl(id, value)) controls[id] = value
        }
        return controls.takeIf { it.isNotEmpty() }?.let { EarbudSettingsSnapshot(updatedAt, it) }
    }

    private fun encode(snapshot: EarbudSettingsSnapshot): String = buildString {
        append(SCHEMA_VERSION)
        append('|')
        append(snapshot.updatedAtMillis)
        append('|')
        append(snapshot.controls.entries.joinToString(";") { (id, value) ->
            id.value.hex() + "=" + value.joinToString("") { it.hex() }
        })
    }

    private fun Byte.hex(): String = (toInt() and 0xff).toString(16).padStart(2, '0')

    private fun keyFor(address: String): String? = address.takeIf { ADDRESS.matches(it) }
        ?.uppercase(Locale.ROOT)?.let { "snapshot_$it" }

    companion object {
        const val PREFERENCES_NAME = "earbud_settings_snapshots"
        private const val SCHEMA_VERSION = "1"
        private const val MAX_CONTROL_BYTES = 32
        private const val MAX_ENCODED_LENGTH = 4096
        private const val HEX_DIGITS = "0123456789abcdefABCDEF"
        private val ADDRESS = Regex("(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}")
        val HEARING_PAIR = setOf(ControlCommandIdentifiers.HEARING_AID, ControlCommandIdentifiers.HEARING_ASSIST_CONFIG)
        private val STORED_CONTROLS = HEARING_PAIR + setOf(
            ControlCommandIdentifiers.PPE_TOGGLE_CONFIG,
            ControlCommandIdentifiers.HPS_GAIN_SWIPE,
            ControlCommandIdentifiers.MIC_MODE,
            ControlCommandIdentifiers.DOUBLE_CLICK_INTERVAL,
            ControlCommandIdentifiers.CLICK_HOLD_INTERVAL,
            ControlCommandIdentifiers.LISTENING_MODE_CONFIGS,
            ControlCommandIdentifiers.ONE_BUD_ANC_MODE,
            ControlCommandIdentifiers.LISTENING_MODE,
            ControlCommandIdentifiers.AUTO_ANSWER_MODE,
            ControlCommandIdentifiers.CHIME_VOLUME,
            ControlCommandIdentifiers.VOLUME_SWIPE_INTERVAL,
            ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG,
            ControlCommandIdentifiers.VOLUME_SWIPE_MODE,
            ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG,
            ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG,
            ControlCommandIdentifiers.AUTO_ANC_STRENGTH,
            ControlCommandIdentifiers.ALLOW_OFF_OPTION,
            ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG,
            ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE,
        )
    }
}

internal fun ATTHandles.acceptsSettings(value: ByteArray): Boolean = when (this) {
    ATTHandles.LOUD_SOUND_REDUCTION -> value.size in 1..512 && value[0].toInt() in 0..1
    ATTHandles.HEARING_AID -> value.size in 104..512 && value.finiteFloats(4)
    ATTHandles.TRANSPARENCY -> value.size in 100..512 && value.finiteFloats(0)
}

private fun ByteArray.finiteFloats(offset: Int): Boolean {
    val buffer = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
    return (offset until 100 step 4).all { buffer.getFloat(it).isFinite() }
}
