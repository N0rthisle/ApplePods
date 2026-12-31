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

package io.github.n0rthisle.applepods.data

import android.os.Parcelable
import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.parcelize.Parcelize

// TODO: Remove everything but Battery-related stuff

enum class Enums(val value: ByteArray) {
    NOISE_CANCELLATION(byteArrayOf(0x0d)),
    PREFIX(byteArrayOf(0x04, 0x00, 0x04, 0x00)),
    SETTINGS(byteArrayOf(0x09, 0x00)),
    NOISE_CANCELLATION_PREFIX(PREFIX.value + SETTINGS.value + NOISE_CANCELLATION.value),
    CONVERSATION_AWARENESS_RECEIVE_PREFIX(PREFIX.value + byteArrayOf(0x4b, 0x00, 0x02, 0x00)),
}

object BatteryComponent {
    const val HEADPHONES = 1
    const val LEFT = 4
    const val RIGHT = 2
    const val CASE = 8
}

object BatteryStatus {
    const val CHARGING = 1
    const val NOT_CHARGING = 2
    const val DISCONNECTED = 4
    const val OPTIMIZED_CHARGING = 5
}

@Immutable
@Parcelize
data class Battery(val component: Int, val level: Int, val status: Int) : Parcelable {
    fun getComponentName(): String? {
        return when (component) {
            BatteryComponent.HEADPHONES -> "HEADPHONES"
            BatteryComponent.LEFT -> "LEFT"
            BatteryComponent.RIGHT -> "RIGHT"
            BatteryComponent.CASE -> "CASE"
            else -> null
        }
    }

    fun getStatusName(): String? {
        return when (status) {
            BatteryStatus.CHARGING -> "CHARGING"
            BatteryStatus.NOT_CHARGING -> "NOT_CHARGING"
            BatteryStatus.DISCONNECTED -> "DISCONNECTED"
            BatteryStatus.OPTIMIZED_CHARGING -> "OPTIMIZED_CHARGING"
            else -> null
        }
    }
}

enum class NoiseControlMode {
    OFF,  NOISE_CANCELLATION, TRANSPARENCY, ADAPTIVE
}

class AirPodsNotifications {
    companion object {
        const val AIRPODS_CONNECTED = "io.github.n0rthisle.applepods.AIRPODS_CONNECTED"
        const val AIRPODS_L2CAP_CONNECTED = "io.github.n0rthisle.applepods.AIRPODS_CONNECTED"
        const val AIRPODS_DATA = "io.github.n0rthisle.applepods.AIRPODS_DATA"
        const val EAR_DETECTION_DATA = "io.github.n0rthisle.applepods.EAR_DETECTION_DATA"
        const val ANC_DATA = "io.github.n0rthisle.applepods.ANC_DATA"
        const val BATTERY_DATA = "io.github.n0rthisle.applepods.BATTERY_DATA"
        const val EXTRA_BATTERY_FRESH_SAMPLE = "battery_fresh_sample"
        const val EXTRA_CONNECTION_GENERATION = "connection_generation"
        const val CA_DATA = "io.github.n0rthisle.applepods.CA_DATA"
        const val AIRPODS_DISCONNECTED = "io.github.n0rthisle.applepods.AIRPODS_DISCONNECTED"
        const val AIRPODS_CONNECTION_DETECTED = "io.github.n0rthisle.applepods.AIRPODS_CONNECTION_DETECTED"
        const val EQ_DATA = "io.github.n0rthisle.applepods.HEADPHONE_ACCOMMODATION"
        const val AIRPODS_INFORMATION_UPDATED = "io.github.n0rthisle.applepods.AIRPODS_INFORMATION_UPDATED"
    }

    class EarDetection {
        private val notificationBit = 6.toByte()
        private val notificationPrefix = Enums.PREFIX.value + notificationBit

        var status: List<Byte> = listOf(0x01, 0x01)

        fun setStatus(data: ByteArray, overEar: Boolean = false) {
            // A headset has one primary wear sensor state, not two independently removable buds.
            status = listOf(data[6], if (overEar) 0x03.toByte() else data[7])
        }

        fun isEarDetectionData(data: ByteArray): Boolean {
            if (data.size != 8) {
                return false
            }
            val prefixHex = notificationPrefix.joinToString("") { "%02x".format(it) }
            val dataHex = data.joinToString("") { "%02x".format(it) }
            return dataHex.startsWith(prefixHex)
        }
    }

    class ANC {
        private val notificationPrefix = Enums.NOISE_CANCELLATION_PREFIX.value

        var status: Int = 1
            private set

        fun isANCData(data: ByteArray): Boolean {
            if (data.size != 11) {
                return false
            }
            val prefixHex = notificationPrefix.joinToString("") { "%02x".format(it) }
            val dataHex = data.joinToString("") { "%02x".format(it) }
            return dataHex.startsWith(prefixHex)
        }

        fun setStatus(data: ByteArray) {
            when (data.size) {
                // if the whole packet is given
                11 -> {
                    status = data[7].toInt()
                }
                // if only the data is given
                1 -> {
                    status = data[0].toInt()
                }
                // if the value of control command is given
                4 -> {
                    status = data[0].toInt()
                }
                else -> {
                    Log.d("ANC", "Invalid ANC data size: ${data.size}")
                }
            }
        }

        val name: String =
            when (status) {
                1 -> "OFF"
                2 -> "ON"
                3 -> "TRANSPARENCY"
                4 -> "ADAPTIVE"
                else -> "UNKNOWN"
            }

    }

    class BatteryNotification {
        @Volatile private var samples: List<Battery> = emptyList()

        fun setBatteryDirect(batteries: List<Battery>) {
            samples = batteries.toList()
        }

        // AACP 0x04: one five-byte entry per component. Max reports a single 0x01 entry.
        // Validate the entire packet before allowing the service to mark a session sample fresh.
        fun setBattery(data: ByteArray): Boolean {
            if (data.size < 7 || !data.copyOfRange(0, 6).contentEquals(byteArrayOf(4, 0, 4, 0, 4, 0))) return false
            val count = data[6].toInt()
            if (count !in 1..3 || data.size != 7 + count * 5) return false
            val result = mutableListOf<Battery>()
            repeat(count) { index ->
                val offset = 7 + index * 5
                val component = data[offset].toInt()
                when (component) {
                    BatteryComponent.HEADPHONES -> if (count != 1) return false
                    BatteryComponent.LEFT, BatteryComponent.RIGHT, BatteryComponent.CASE -> Unit
                    else -> return false
                }
                if (result.any { it.component == component }) return false
                result.add(Battery(component, data[offset + 2].toInt() and 0xff, data[offset + 3].toInt()))
            }
            samples = result.sortedBy {
                when (it.component) {
                    BatteryComponent.RIGHT -> 1
                    BatteryComponent.CASE -> 2
                    else -> 0
                }
            }
            return true
        }

        fun getBattery(): List<Battery> = samples
    }

    class ConversationalAwarenessNotification {
        @Suppress("PrivatePropertyName")
        private val NOTIFICATION_PREFIX = Enums.CONVERSATION_AWARENESS_RECEIVE_PREFIX.value

        var status: Byte = 0
            private set

        fun isConversationalAwarenessData(data: ByteArray): Boolean {
            if (data.size != 10) {
                return false
            }
            val prefixHex = NOTIFICATION_PREFIX.joinToString("") { "%02x".format(it) }
            val dataHex = data.joinToString("") { "%02x".format(it) }
            return dataHex.startsWith(prefixHex)
        }

        fun setData(data: ByteArray): Boolean {
            if (!isConversationalAwarenessData(data)) {
                return false
            }
            status = data[9]
            return true
        }
    }
}

fun isHeadTrackingData(data: ByteArray): Boolean {
    if (data.size <= 60) return false

    val prefixPattern = byteArrayOf(
        0x04, 0x00, 0x04, 0x00, 0x17, 0x00, 0x00, 0x00,
        0x10, 0x00
    )

    for (i in prefixPattern.indices) {
        if (data[i] != prefixPattern[i]) return false
    }

    if (data[10] != 0x44.toByte() && data[10] != 0x45.toByte()) return false

    if (data[11] != 0x00.toByte()) return false

    return true
}
