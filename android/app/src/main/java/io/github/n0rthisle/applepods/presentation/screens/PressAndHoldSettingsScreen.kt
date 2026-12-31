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
import io.github.n0rthisle.applepods.data.StemAction
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.presentation.components.StyledListItem
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import io.github.n0rthisle.applepods.presentation.viewmodel.ListeningMode

@Composable
fun LongPress(viewModel: AirPodsViewModel, name: String) {
    val features = viewModel.secondaryFeatures
    val state by features.states.collectAsState(initial = features.currentState)
    val action = if (name.equals("left", ignoreCase = true)) state.leftAction else state.rightAction
    FeaturePageLayout(state, supported = Capability.LISTENING_MODE in state.capabilities) {
        StyledList {
            StyledListItem(name = stringResource(R.string.noise_control), selected = action == StemAction.CYCLE_NOISE_CONTROL_MODES,
                onClick = { features.setLongPressAction(name, StemAction.CYCLE_NOISE_CONTROL_MODES) })
            StyledListItem(name = stringResource(R.string.digital_assistant), selected = action == StemAction.DIGITAL_ASSISTANT,
                onClick = { features.setLongPressAction(name, StemAction.DIGITAL_ASSISTANT) })
        }
        if (action == StemAction.CYCLE_NOISE_CONTROL_MODES) {
            val selected = state.listeningModes
            if (selected == null) AwaitingFeatureSettings() else StyledList(
                title = stringResource(R.string.noise_control),
                description = stringResource(R.string.press_and_hold_noise_control_description) + " 至少保留两种模式。"
            ) {
                if (state.offListeningMode) StyledListItem(name = stringResource(R.string.off),
                    description = stringResource(R.string.listening_mode_off_description), selected = ListeningMode.Off in selected,
                    enabled = state.listeningModesConfirmed && (ListeningMode.Off !in selected || selected.size > 2),
                    onClick = { features.toggleListeningMode(ListeningMode.Off) })
                StyledListItem(name = stringResource(R.string.transparency), description = stringResource(R.string.listening_mode_transparency_description),
                    enabled = state.listeningModesConfirmed && (ListeningMode.Transparency !in selected || selected.size > 2),
                    selected = ListeningMode.Transparency in selected, onClick = { features.toggleListeningMode(ListeningMode.Transparency) })
                if (Capability.ADAPTIVE_AUDIO in state.capabilities) StyledListItem(name = stringResource(R.string.adaptive),
                    description = stringResource(R.string.listening_mode_adaptive_description), selected = ListeningMode.Adaptive in selected,
                    enabled = state.listeningModesConfirmed && (ListeningMode.Adaptive !in selected || selected.size > 2),
                    onClick = { features.toggleListeningMode(ListeningMode.Adaptive) })
                StyledListItem(name = stringResource(R.string.noise_cancellation), description = stringResource(R.string.listening_mode_noise_cancellation_description),
                    enabled = state.listeningModesConfirmed && (ListeningMode.NoiseCancellation !in selected || selected.size > 2),
                    selected = ListeningMode.NoiseCancellation in selected, onClick = { features.toggleListeningMode(ListeningMode.NoiseCancellation) })
            }
        }
    }
}
