package io.github.n0rthisle.applepods.presentation.navigation

import top.yukonga.miuix.kmp.nav.core.NavKey
import io.github.n0rthisle.applepods.data.Capability
import kotlinx.serialization.Serializable

@Serializable
sealed interface Screen: NavKey {
    @Serializable
    data object Onboarding: Screen

    @Serializable
    data object AirPodsSettings: Screen

    @Serializable
    data object Rename: Screen

    @Serializable
    data object AppSettings: Screen

    @Serializable
    data object About: Screen

    @Serializable
    data object Troubleshooting: Screen

    @Serializable
    data object HeadTracking: Screen

    @Serializable
    data object Accessibility: Screen

    @Serializable
    data object HearingAid: Screen

    @Serializable
    data object HearingAidAdjustments: Screen

    @Serializable
    data object OpenSourceLicenses: Screen

    @Serializable
    data object ReferenceProjects: Screen

    @Serializable
    data object UpdateHearingTest: Screen

    @Serializable
    data object VersionInfo: Screen

    @Serializable
    data object HearingProtection: Screen

    @Serializable
    data object Equalizer: Screen

    @Serializable
    data class LongPress(
        val bud: String
    ): Screen

    @Serializable
    data class CallControl(
        val action: String
    ): Screen

    @Serializable
    data object MicrophoneSettings: Screen
}

internal val Screen.vendorAttCapability: Capability?
    get() = when (this) {
        Screen.Accessibility, Screen.HearingProtection -> Capability.LOUD_SOUND_REDUCTION
        Screen.HearingAid, Screen.HearingAidAdjustments, Screen.UpdateHearingTest -> Capability.HEARING_AID
        else -> null
    }
