/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.screens

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.presentation.components.StyledToggle
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import io.github.n0rthisle.applepods.presentation.viewmodel.LoudSoundReductionAvailability

@Composable
fun HearingProtectionScreen(viewModel: AirPodsViewModel) {
    val features = viewModel.secondaryFeatures
    val state by features.states.collectAsState(initial = features.currentState)
    LaunchedEffect(state.connected, state.connectionGeneration) {
        if (state.connected) viewModel.requestControlReports()
    }
    FeaturePageLayout(state, supported = Capability.LOUD_SOUND_REDUCTION in state.capabilities || Capability.PPE in state.capabilities) {
        if (Capability.LOUD_SOUND_REDUCTION in state.capabilities &&
            state.loudSoundReductionAvailability != LoudSoundReductionAvailability.UNAVAILABLE) {
            val reduction = state.loudSoundReduction
            if (reduction == null) FeatureMessage(stringResource(R.string.loud_sound_reduction), "正在读取耳机设置。")
            else StyledToggle(
                title = stringResource(R.string.environmental_noise), label = stringResource(R.string.loud_sound_reduction),
                description = stringResource(R.string.loud_sound_reduction_description), checked = reduction, enabled = state.reductionConfirmed,
                onCheckedChange = features::setLoudSoundReduction,
            )
        }
        if (Capability.PPE in state.capabilities) {
            val enabled = state.hearingProtection
            if (enabled == null) AwaitingFeatureSettings() else StyledToggle(
                title = stringResource(R.string.workspace_use), label = stringResource(R.string.ppe),
                description = stringResource(R.string.workspace_use_description), checked = enabled, enabled = state.protectionConfirmed,
                onCheckedChange = features::setHearingProtection,
            )
        }
        if (Capability.PPE !in state.capabilities &&
            state.loudSoundReductionAvailability == LoudSoundReductionAvailability.UNAVAILABLE) {
            FeatureMessage("设置暂不可用", "当前连接未提供此项听力保护设置。")
        }
    }
}
