/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.screens

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.presentation.components.StyledListItem
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun MicrophoneSettingsRoute(viewModel: AirPodsViewModel) {
    val features = viewModel.secondaryFeatures
    val state by features.states.collectAsState(initial = features.currentState)
    LaunchedEffect(state.connected, state.connectionGeneration) {
        if (state.connected) viewModel.requestControlReports()
    }
    FeaturePageLayout(state) {
        MicrophoneSettingsScreen(selectedMode = state.microphoneMode, topPadding = 0.dp, bottomPadding = 0.dp,
            onMicrophoneSettingsChanged = features::setMicrophoneMode)
    }
}

@Composable
fun MicrophoneSettingsScreen(
    selectedMode: Int?,
    topPadding: Dp = 16.dp,
    bottomPadding: Dp = 16.dp,
    onMicrophoneSettingsChanged: (Int) -> Unit,
) {
    StyledList(modifier = Modifier.padding(top = topPadding, bottom = bottomPadding)) {
        StyledListItem(name = stringResource(R.string.microphone_automatic), selected = selectedMode == 0,
            onClick = { onMicrophoneSettingsChanged(0) })
        StyledListItem(name = stringResource(R.string.microphone_always_right), selected = selectedMode == 1,
            onClick = { onMicrophoneSettingsChanged(1) })
        StyledListItem(name = stringResource(R.string.microphone_always_left), selected = selectedMode == 2,
            onClick = { onMicrophoneSettingsChanged(2) })
    }
}
