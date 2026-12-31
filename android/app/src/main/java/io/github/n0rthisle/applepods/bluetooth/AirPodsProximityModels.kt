/*
 * LibrePods - AirPods liberated from Apple's ecosystem
 * Adapted from cfy114514/librepods, commit c95402a697fc8a506870cc7d332a2b23e8ab7c76.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.bluetooth

import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.data.MaxVariant

/** Model identification for Apple's 0x07 proximity manufacturer data (company ID excluded). */
internal object AirPodsProximityModels {
    private val modelNames = mapOf(
        0x0E20 to "AirPods Pro",
        0x1420 to "AirPods Pro 2",
        0x2420 to "AirPods Pro 2 (USB-C)",
        0x0220 to "AirPods 1",
        0x0F20 to "AirPods 2",
        0x1320 to "AirPods 3",
        0x1920 to "AirPods 4",
        0x1B20 to "AirPods 4 (ANC)",
        // Preserve ApplePods' existing byte-order convention: wire bytes 30 20 / 36 20.
        // AirPodsDesktop names the same IDs 0x2030 / 0x2036 (little-endian):
        // https://github.com/SpriteOvO/AirPodsDesktop/commit/71fbb5e961991dd614e2c58bbadfb918b9441e92
        // The reference maps both to the family, not to individual case/capability variants.
        0x3020 to "AirPods 5",
        0x3620 to "AirPods 5"
    )

    fun isValid(data: ByteArray): Boolean =
        data.size >= 27 && data[0] == 0x07.toByte() && data[1] == 0x19.toByte()

    private fun modelId(data: ByteArray): Int {
        require(isValid(data)) { "Expected a complete AirPods proximity message" }
        return ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
    }

    fun maxVariant(data: ByteArray): MaxVariant? {
        val id = modelId(data)
        return MaxVariant.entries.firstOrNull { it.proximityId == id }
    }

    // Max uses only the broadcasting component. Secondary and case fields may contain zeroes.
    fun headsetBattery(data: ByteArray, decrypted: ByteArray?): Battery? {
        val raw = decrypted?.getOrNull(1)?.toInt()?.and(0xff)
        val precise = raw?.and(0x7f)?.takeIf { it <= 100 }
        val nibble = data[6].toInt() and 0x0f
        val level = precise ?: nibble.takeIf { it <= 10 }?.times(10) ?: return null
        val charging = if (precise != null) raw and 0x80 != 0 else data[7].toInt() and 0x10 != 0
        return Battery(BatteryComponent.HEADPHONES, level,
            if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING)
    }

    fun getModelName(data: ByteArray): String {
        when (maxVariant(data)) {
            MaxVariant.LIGHTNING -> return "AirPods Max"
            MaxVariant.USB_C -> return "AirPods Max (USB-C)"
            MaxVariant.MAX_2 -> return "AirPods Max 2"
            null -> Unit
        }
        val modelId = modelId(data)
        // Do not reject new models merely because their ID is not in this table.
        return modelNames[modelId] ?: "Unknown ($modelId)"
    }
}
