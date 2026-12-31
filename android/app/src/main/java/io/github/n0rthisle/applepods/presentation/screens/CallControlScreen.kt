/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.screens

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.presentation.components.StyledListItem
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun CallControlScreen(viewModel: AirPodsViewModel, action: String, onCallControlValueChanged: (Boolean) -> Unit) {
    val features = viewModel.secondaryFeatures
    val state by features.states.collectAsState(initial = features.currentState)
    val muteAction = action == stringResource(R.string.mute_unmute)
    FeaturePageLayout(state) {
        val flipped = state.callControlFlipped
        if (flipped == null) AwaitingFeatureSettings() else {
            val pressOnce = muteAction == !flipped
            StyledList {
                StyledListItem(name = stringResource(R.string.press_once), selected = pressOnce,
                    onClick = { onCallControlValueChanged(!muteAction) })
                StyledListItem(name = stringResource(R.string.press_twice), selected = !pressOnce,
                    onClick = { onCallControlValueChanged(muteAction) })
            }
        }
    }
}
