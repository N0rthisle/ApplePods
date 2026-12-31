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

@Composable
fun HearingAidAdjustmentsScreen(viewModel: AirPodsViewModel) {
    val features = viewModel.secondaryFeatures
    val state by features.states.collectAsState(initial = features.currentState)
    LaunchedEffect(state.connected, state.connectionGeneration) {
        if (state.connected) viewModel.requestControlReports()
    }
    FeaturePageLayout(state, supported = Capability.HEARING_AID in state.capabilities, requiresBridge = true) {
        val settings = state.hearingAid
        if (settings == null) AwaitingAttSettings(state) else {
            AudioAdjustmentsEditor(settings = settings, enabled = state.hearingSettingsConfirmed, onSettingsChange = features::setHearingAid)
            val swipe = state.amplificationSwipe
            if (swipe == null) FeatureMessage(stringResource(R.string.swipe_to_control_amplification), "正在读取耳机设置。") else StyledToggle(
                label = stringResource(R.string.swipe_to_control_amplification), checked = swipe, enabled = state.amplificationSwipeConfirmed,
                description = stringResource(R.string.swipe_amplification_description), onCheckedChange = features::setAmplificationSwipe)
        }
    }
}
