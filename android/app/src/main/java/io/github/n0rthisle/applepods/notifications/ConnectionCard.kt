package io.github.n0rthisle.applepods.notifications

import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.data.AirPodsBase
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.data.NoiseControlMode

internal data class ConnectionCard(
    val connection: AacpConnectionSnapshot,
    val name: String,
    val image: Int,
    val batteryText: String,
    val target: NoiseControlMode?,
) {
    companion object {
        fun from(
            connection: AacpConnectionSnapshot,
            name: String,
            model: AirPodsBase?,
            batteries: List<Battery>,
            confirmedMode: Int?,
        ): ConnectionCard? {
            if (!connection.connected || connection.deviceAddress.isNullOrBlank()) return null
            fun level(component: Int) = batteries.firstOrNull {
                it.component == component && it.status != BatteryStatus.DISCONNECTED && it.level in 0..100
            }?.level
            val left = level(BatteryComponent.LEFT)
            val right = level(BatteryComponent.RIGHT)
            val case = level(BatteryComponent.CASE)
            fun percent(value: Int?) = value?.let { "$it%" } ?: "—"
            val single = model?.capabilities?.contains(Capability.OVER_EAR) == true ||
                batteries.singleOrNull()?.component == BatteryComponent.HEADPHONES
            val batteryText = if (single) "电量 ${percent(level(BatteryComponent.HEADPHONES))}" else listOfNotNull(
                "左 ${percent(left)}",
                "右 ${percent(right)}",
                case?.let { "盒 $it%" },
            ).joinToString("  ")
            return ConnectionCard(
                connection,
                name.ifBlank { model?.name ?: "AirPods" },
                model?.budsRes ?: if (single) R.drawable.airpods_max_usbc_buds else R.drawable.airpods_pro_2_buds,
                batteryText,
                switchTarget(confirmedMode, model?.capabilities.orEmpty()),
            )
        }

        fun switchTarget(mode: Int?, capabilities: Set<Capability>): NoiseControlMode? {
            if (Capability.LISTENING_MODE !in capabilities || mode == null) return null
            return when (NoiseControlMode.entries.getOrNull(mode - 1)) {
                NoiseControlMode.NOISE_CANCELLATION ->
                    when {
                        Capability.ADAPTIVE_AUDIO in capabilities -> NoiseControlMode.ADAPTIVE
                        Capability.OVER_EAR in capabilities -> NoiseControlMode.TRANSPARENCY
                        else -> null
                    }
                NoiseControlMode.ADAPTIVE, NoiseControlMode.TRANSPARENCY, NoiseControlMode.OFF ->
                    NoiseControlMode.NOISE_CANCELLATION
                null -> null
            }
        }
    }
}
