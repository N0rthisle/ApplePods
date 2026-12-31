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

import io.github.n0rthisle.applepods.R

open class AirPodsBase(
    val modelNumber: List<String>,
    val name: String,
    val displayName: String = "AirPods",
    val manufacturer: String = "苹果公司",
    val budCaseRes: Int,
    val budsRes: Int,
    val leftBudsRes: Int = budsRes,
    val rightBudsRes: Int = budsRes,
    val caseRes: Int = budsRes,
    val capabilities: Set<Capability>
)
enum class Capability {
    LISTENING_MODE,
    CONVERSATION_AWARENESS,
    STEM_CONFIG,
    HEAD_GESTURES,
    LOUD_SOUND_REDUCTION,
    PPE,
    SLEEP_DETECTION,
    HEARING_AID,
    ADAPTIVE_AUDIO,
    ADAPTIVE_VOLUME,
    SWIPE_FOR_VOLUME,
    HRM,
    OVER_EAR
}

class AirPods: AirPodsBase(
    modelNumber = listOf("A1523", "A1722"),
    name = "AirPods 1",
    budCaseRes = R.drawable.airpods_1_buds,
    budsRes = R.drawable.airpods_1_buds,
    leftBudsRes = R.drawable.airpods_1_left,
    rightBudsRes = R.drawable.airpods_1_right,
    caseRes = R.drawable.airpods_1_case,
    capabilities = emptySet()
)

class AirPods2: AirPodsBase(
    modelNumber = listOf("A2032", "A2031"),
    name = "AirPods 2",
    budCaseRes = R.drawable.airpods_2_buds,
    budsRes = R.drawable.airpods_2_buds,
    leftBudsRes = R.drawable.airpods_2_left,
    rightBudsRes = R.drawable.airpods_2_right,
    caseRes = R.drawable.airpods_2_case,
    capabilities = emptySet()
)

class AirPods3: AirPodsBase(
    modelNumber = listOf("A2565", "A2564"),
    name = "AirPods 3",
    budCaseRes = R.drawable.airpods_3_buds,
    budsRes = R.drawable.airpods_3_buds,
    leftBudsRes = R.drawable.airpods_3_left,
    rightBudsRes = R.drawable.airpods_3_right,
    caseRes = R.drawable.airpods_3_case,
    capabilities = setOf(
        Capability.HEAD_GESTURES
    )
)

class AirPods4: AirPodsBase(
    modelNumber = listOf("A3053", "A3050", "A3054"),
    name = "AirPods 4",
    budCaseRes = R.drawable.airpods_4_buds,
    budsRes = R.drawable.airpods_4_buds,
    leftBudsRes = R.drawable.airpods_4_left,
    rightBudsRes = R.drawable.airpods_4_right,
    caseRes = R.drawable.airpods_4_case,
    capabilities = setOf(
        Capability.HEAD_GESTURES,
        Capability.SLEEP_DETECTION,
        Capability.ADAPTIVE_VOLUME
    )
)

class AirPods4ANC: AirPodsBase(
    modelNumber = listOf("A3056", "A3055", "A3057"),
    name = "AirPods 4（主动降噪款）",
    budCaseRes = R.drawable.airpods_4_anc_buds,
    budsRes = R.drawable.airpods_4_anc_buds,
    leftBudsRes = R.drawable.airpods_4_anc_left,
    rightBudsRes = R.drawable.airpods_4_anc_right,
    caseRes = R.drawable.airpods_4_anc_case,
    capabilities = setOf(
        Capability.LISTENING_MODE,
        Capability.CONVERSATION_AWARENESS,
        Capability.HEAD_GESTURES,
        Capability.ADAPTIVE_AUDIO,
        Capability.SLEEP_DETECTION,
        Capability.ADAPTIVE_VOLUME,
        Capability.STEM_CONFIG
    )
)

// Model numbers: https://support.apple.com/109525
// Feature differences: https://www.apple.com/airpods-5/specs/
// Initial AACP capability mapping follows cfy114514/applepods; hardware validation is pending.
class AirPods5: AirPodsBase(
    modelNumber = listOf("A3531", "A3532", "A3533"),
    name = "AirPods 5",
    displayName = "AirPods 5",
    budCaseRes = R.drawable.airpods_5_buds,
    budsRes = R.drawable.airpods_5_buds,
    leftBudsRes = R.drawable.airpods_5_left,
    rightBudsRes = R.drawable.airpods_5_right,
    caseRes = R.drawable.airpods_5_case,
    capabilities = setOf(
        Capability.LISTENING_MODE,
        Capability.CONVERSATION_AWARENESS,
        Capability.HEAD_GESTURES,
        Capability.ADAPTIVE_AUDIO,
        Capability.SLEEP_DETECTION,
        Capability.ADAPTIVE_VOLUME,
        Capability.STEM_CONFIG
    )
)

class AirPods5Wireless: AirPodsBase(
    modelNumber = listOf("A3439", "A3440", "A3441"),
    name = "AirPods 5（无线充电盒款）",
    displayName = "AirPods 5（无线充电盒款）",
    budCaseRes = R.drawable.airpods_5_wireless_buds,
    budsRes = R.drawable.airpods_5_wireless_buds,
    leftBudsRes = R.drawable.airpods_5_wireless_left,
    rightBudsRes = R.drawable.airpods_5_wireless_right,
    caseRes = R.drawable.airpods_5_wireless_case,
    capabilities = setOf(
        Capability.LISTENING_MODE,
        Capability.CONVERSATION_AWARENESS,
        Capability.HEAD_GESTURES,
        Capability.ADAPTIVE_AUDIO,
        Capability.SLEEP_DETECTION,
        Capability.ADAPTIVE_VOLUME,
        Capability.STEM_CONFIG,
        Capability.SWIPE_FOR_VOLUME
    )
)

enum class MaxVariant(val number: String, val proximityId: Int, val label: String) {
    LIGHTNING("A2096", 0x0A20, "AirPods Max（Lightning）"),
    USB_C("A3184", 0x1F20, "AirPods Max（USB-C）"),
    MAX_2("A3454", 0x2D20, "AirPods Max 2");

    companion object {
        fun fromNumber(number: String?) = entries.firstOrNull { it.number.equals(number?.trim(), true) }
    }
}

// Product artwork from Spottq/librepods, PR #767. Both USB-C generations share the same render.
class AirPodsMax(val variant: MaxVariant) : AirPodsBase(
    modelNumber = listOf(variant.number),
    name = variant.label,
    displayName = variant.label,
    budCaseRes = variant.artwork,
    budsRes = variant.artwork,
    capabilities = buildSet {
        add(Capability.OVER_EAR)
        add(Capability.LISTENING_MODE)
        if (variant == MaxVariant.MAX_2) {
            add(Capability.ADAPTIVE_AUDIO)
            add(Capability.ADAPTIVE_VOLUME)
            add(Capability.CONVERSATION_AWARENESS)
            add(Capability.LOUD_SOUND_REDUCTION)
            add(Capability.HEAD_GESTURES)
        }
    }
)

private val MaxVariant.artwork: Int
    get() = if (this == MaxVariant.LIGHTNING) R.drawable.airpods_max_buds else R.drawable.airpods_max_usbc_buds

class AirPodsPro1: AirPodsBase(
    modelNumber = listOf("A2084", "A2083"),
    name = "AirPods Pro 1",
    displayName = "AirPods Pro",
    budCaseRes = R.drawable.airpods_pro_1_buds,
    budsRes = R.drawable.airpods_pro_1_buds,
    leftBudsRes = R.drawable.airpods_pro_1_left,
    rightBudsRes = R.drawable.airpods_pro_1_right,
    caseRes = R.drawable.airpods_pro_1_case,
    capabilities = setOf(
        Capability.LISTENING_MODE
    )
)

class AirPodsPro2Lightning: AirPodsBase(
    modelNumber = listOf("A2931", "A2699", "A2698"),
    name = "AirPods Pro 2（磁吸充电盒，闪电接口）",
    displayName = "AirPods Pro",
    budCaseRes = R.drawable.airpods_pro_2,
    budsRes = R.drawable.airpods_pro_2_buds,
    leftBudsRes = R.drawable.airpods_pro_2_left,
    rightBudsRes = R.drawable.airpods_pro_2_right,
    caseRes = R.drawable.airpods_pro_2_case,
    capabilities = setOf(
        Capability.LISTENING_MODE,
        Capability.CONVERSATION_AWARENESS,
        Capability.STEM_CONFIG,
        Capability.LOUD_SOUND_REDUCTION,
        Capability.SLEEP_DETECTION,
        Capability.HEARING_AID,
        Capability.ADAPTIVE_AUDIO,
        Capability.ADAPTIVE_VOLUME,
        Capability.SWIPE_FOR_VOLUME,
        Capability.HEAD_GESTURES
    )
)

class AirPodsPro2USBC: AirPodsBase(
    modelNumber = listOf("A3047", "A3048", "A3049"),
    name = "AirPods Pro 2（磁吸充电盒，USB-C 接口）",
    displayName = "AirPods Pro",
    budCaseRes = R.drawable.airpods_pro_2,
    budsRes = R.drawable.airpods_pro_2_buds,
    leftBudsRes = R.drawable.airpods_pro_2_left,
    rightBudsRes = R.drawable.airpods_pro_2_right,
    caseRes = R.drawable.airpods_pro_2_case,
    capabilities = setOf(
        Capability.LISTENING_MODE,
        Capability.CONVERSATION_AWARENESS,
        Capability.STEM_CONFIG,
        Capability.LOUD_SOUND_REDUCTION,
        Capability.SLEEP_DETECTION,
        Capability.HEARING_AID,
        Capability.ADAPTIVE_AUDIO,
        Capability.ADAPTIVE_VOLUME,
        Capability.SWIPE_FOR_VOLUME,
        Capability.HEAD_GESTURES
    )
)

class AirPodsPro3: AirPodsBase(
    modelNumber = listOf("A3063", "A3064", "A3065"),
    name = "AirPods Pro 3",
    displayName = "AirPods Pro",
    budCaseRes = R.drawable.airpods_pro_3_buds,
    budsRes = R.drawable.airpods_pro_3_buds,
    leftBudsRes = R.drawable.airpods_pro_3_left,
    rightBudsRes = R.drawable.airpods_pro_3_right,
    caseRes = R.drawable.airpods_pro_3_case,
    capabilities = setOf(
        Capability.LISTENING_MODE,
        Capability.CONVERSATION_AWARENESS,
        Capability.HEAD_GESTURES,
        Capability.STEM_CONFIG,
        Capability.LOUD_SOUND_REDUCTION,
        Capability.PPE,
        Capability.SLEEP_DETECTION,
        Capability.HEARING_AID,
        Capability.ADAPTIVE_AUDIO,
        Capability.ADAPTIVE_VOLUME,
        Capability.SWIPE_FOR_VOLUME,
        Capability.HRM
    )
)

data class AirPodsInstance(
    val name: String,
    val model: AirPodsBase,
    val actualModelNumber: String,
    val serialNumber: String?,
    val leftSerialNumber: String?,
    val rightSerialNumber: String?,
    val version1: String?,
    val version2: String?,
    val version3: String?,
)

object AirPodsModels {
    val models: List<AirPodsBase> = listOf(
        AirPods(),
        AirPods2(),
        AirPods3(),
        AirPods4(),
        AirPods4ANC(),
        AirPods5(),
        AirPods5Wireless(),
        AirPodsPro1(),
        AirPodsPro2Lightning(),
        AirPodsPro2USBC(),
        AirPodsPro3()
    ) + MaxVariant.entries.map(::AirPodsMax)

    fun getModelByModelNumber(modelNumber: String): AirPodsBase? {
        val number = modelNumber.trim().uppercase()
        return models.find { number in it.modelNumber }
    }
}
